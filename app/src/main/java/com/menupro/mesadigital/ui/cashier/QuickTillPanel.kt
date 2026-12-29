package com.menupro.mesadigital.ui.cashier

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import com.menupro.mesadigital.network.CategoriaApi
import com.menupro.mesadigital.network.ProdutoApi
import com.menupro.mesadigital.network.VariacaoRequest
import com.menupro.mesadigital.ui.admin.TILL_TILE_PALETTE
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.currencySymbol
import com.menupro.mesadigital.ui.i18n.t
import java.text.NumberFormat
import java.util.Locale

internal fun parseTillTileColor(hex: String?, fallback: Color = Color(0xFF37474F)): Color {
    if (hex.isNullOrBlank()) return fallback
    return runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(fallback)
}

@Composable
fun QuickTillPanel(
    catalogProducts: List<ProdutoApi>,
    catalogCategories: List<CategoriaApi>,
    isLoadingCatalog: Boolean,
    selectedCategoryId: String?,
    quickCart: List<QuickTillCartItem>,
    quantityMultiplier: Int,
    discountAmount: Double,
    appliedPayments: List<QuickTillPartialPayment>,
    isCheckingOut: Boolean,
    isEditingBoard: Boolean,
    isLookingUpBarcode: Boolean,
    lastScannedFeedback: String?,
    lastScannedWasMiss: Boolean,
    userProfile: String,
    maxDiscountPercent: Double,
    currencyFormat: NumberFormat,
    onSelectCategory: (String?) -> Unit,
    onProductTap: (ProdutoApi) -> Unit,
    onSetMultiplier: (Int) -> Unit,
    onUpdateItemQty: (lineKey: String, delta: Int) -> Unit,
    onClearCart: () -> Unit,
    onOpenItemClick: () -> Unit,
    onOpenBarcodeDialog: () -> Unit,
    onClearScannedFeedback: () -> Unit,
    onApplyDiscountPercent: (Double) -> Unit,
    onRemoveAppliedPayment: (Int) -> Unit,
    onOpenVoucherDialog: () -> Unit,
    onStartCardPayment: (method: String) -> Unit,
    onCheckout: (method: String) -> Unit,
    onToggleEditBoard: () -> Unit,
    onOpenManageQuickProducts: () -> Unit,
    onReorderQuickBoard: (fromIndex: Int, toIndex: Int) -> Unit,
    onCommitQuickBoardOrder: () -> Unit
) {
    val appLocale = LocalAppLocale.current
    val totals = remember(quickCart, discountAmount, appliedPayments) {
        calculateQuickTillTotals(quickCart, discountAmount, appliedPayments)
    }
    var showDiscountDialog by remember { mutableStateOf(false) }

    val canEditBoard = userProfile in setOf("admin", "gerente")

    // In Edit Board mode, ONLY show pinned Quick Board products for clean drag-and-drop reordering
    val visibleProducts = remember(catalogProducts, selectedCategoryId, isEditingBoard) {
        if (isEditingBoard) {
            sortQuickTillShortcuts(catalogProducts)
        } else {
            when (selectedCategoryId) {
                null -> sortQuickTillShortcuts(catalogProducts)
                QUICK_CATEGORY_ALL -> catalogProducts
                    .filter { it.disponivel }
                    .sortedBy { it.nome.lowercase() }
                else -> catalogProducts
                    .filter { it.disponivel && it.categoriaId == selectedCategoryId }
                    .sortedBy { it.nome.lowercase() }
            }
        }
    }

    val sectionTitle = when {
        isEditingBoard -> t("★ Rápidos (Edição)", "★ Quick Board (Edit)")
        selectedCategoryId == null -> t("★ Rápidos", "★ Quick")
        selectedCategoryId == QUICK_CATEGORY_ALL -> t("Todos", "All")
        else -> catalogCategories.firstOrNull { it.id == selectedCategoryId }?.nome
            ?: t("Produtos", "Products")
    }

    // Drag & drop tracking (root coordinate space avoids LazyVerticalGrid wrapper offset drift)
    val itemBounds = remember { mutableStateMapOf<String, Rect>() }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var dragStartCenter by remember { mutableStateOf(Offset.Zero) }
    val latestVisible by rememberUpdatedState(visibleProducts)
    val latestOnReorder by rememberUpdatedState(onReorderQuickBoard)
    val latestOnCommit by rememberUpdatedState(onCommitQuickBoardOrder)

    LaunchedEffect(isEditingBoard) {
        if (!isEditingBoard) {
            draggingId = null
            dragOffset = Offset.Zero
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // LEFT COLUMN (0.30f): Compact receipt-style sale list (8-10 visible rows without scrolling)
        Surface(
            modifier = Modifier
                .weight(0.30f)
                .fillMaxHeight(),
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF1F1F1F),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val totalItems = quickCart.sumOf { it.quantidade }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            t("Comanda", "Sale"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = Color.White,
                            maxLines = 1
                        )
                        Text(
                            "($totalItems)",
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Button(
                            onClick = onOpenItemClick,
                            enabled = !isCheckingOut,
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35)),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp), tint = Color.White)
                            Spacer(Modifier.width(2.dp))
                            Text(
                                t("Manual", "Open Item"),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                        if (quickCart.isNotEmpty()) {
                            IconButton(
                                onClick = onClearCart,
                                enabled = !isCheckingOut,
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    Icons.Default.DeleteSweep,
                                    contentDescription = t("Limpar", "Clear"),
                                    tint = Color(0xFFEF5350),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                // Cart items (compact receipt rows)
                if (quickCart.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Default.PointOfSale,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.22f),
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                t("Toque nos itens ao lado", "Tap products to add"),
                                fontSize = 12.sp,
                                color = Color.Gray,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        items(quickCart, key = { it.lineKey }) { item ->
                            QuickCartLineRow(
                                item = item,
                                currencyFormat = currencyFormat,
                                enabled = !isCheckingOut,
                                onDecrease = { onUpdateItemQty(item.lineKey, -1) },
                                onIncrease = { onUpdateItemQty(item.lineKey, +1) }
                            )
                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                        }
                    }
                }

                // Single compact row: Multiplier pills + Discount button
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(30.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(1, 2, 3, 5).forEach { mult ->
                            val selected = quantityMultiplier == mult
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (selected) Color(0xFFFF6B35) else Color(0xFF2D2D2D),
                                modifier = Modifier
                                    .height(26.dp)
                                    .clickable { onSetMultiplier(mult) }
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "×$mult",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (totals.discount > 0) Color(0xFF2E7D32).copy(alpha = 0.35f) else Color(0xFF2D2D2D),
                        border = BorderStroke(1.dp, if (totals.discount > 0) Color(0xFF4CAF50) else Color(0xFFFFB74D).copy(alpha = 0.6f)),
                        modifier = Modifier
                            .height(26.dp)
                            .clickable(enabled = quickCart.isNotEmpty() && !isCheckingOut) {
                                showDiscountDialog = true
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                Icons.Default.Percent,
                                contentDescription = null,
                                tint = if (totals.discount > 0) Color(0xFF81C784) else Color(0xFFFFB74D),
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = if (totals.discount > 0) {
                                    "-${currencyFormat.format(totals.discount)}"
                                } else {
                                    t("Desc", "Disc")
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (totals.discount > 0) Color(0xFF81C784) else Color(0xFFFFB74D),
                                maxLines = 1
                            )
                        }
                    }
                }

                // Compact totals block
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.White.copy(alpha = 0.06f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (totals.discount > 0) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(t("Subtotal", "Subtotal"), fontSize = 11.sp, color = Color.LightGray)
                                Text(currencyFormat.format(totals.subtotal), fontSize = 11.sp, color = Color.LightGray)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(t("Desconto", "Discount"), fontSize = 11.sp, color = Color(0xFF81C784))
                                Text("-${currencyFormat.format(totals.discount)}", fontSize = 11.sp, color = Color(0xFF81C784))
                            }
                        }
                        if (appliedPayments.isNotEmpty()) {
                            appliedPayments.forEachIndexed { idx, p ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Voucher${if (!p.observacao.isNullOrBlank() && p.observacao != "Voucher") " (${p.observacao})" else ""}",
                                        fontSize = 11.sp,
                                        color = Color(0xFF90CAF9),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "-${currencyFormat.format(p.valor)}",
                                            fontSize = 11.sp,
                                            color = Color(0xFF90CAF9),
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        IconButton(
                                            onClick = { onRemoveAppliedPayment(idx) },
                                            enabled = !isCheckingOut,
                                            modifier = Modifier.size(18.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Close,
                                                contentDescription = t("Remover", "Remove"),
                                                tint = Color(0xFFEF5350),
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (totals.paidSoFar > 0) t("RESTANTE", "DUE") else t("TOTAL", "TOTAL"),
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = Color.White
                            )
                            Text(
                                currencyFormat.format(totals.remaining),
                                fontWeight = FontWeight.Bold,
                                fontSize = 21.sp,
                                color = Color(0xFF4CAF50)
                            )
                        }
                    }
                }

                // Country-specific payment buttons (UK vs BR)
                val canPay = quickCart.isNotEmpty() && !isCheckingOut
                if (appLocale.isUk) {
                    QuickPayButton(
                        label = "Card (Chip & Pin)",
                        icon = Icons.Default.CreditCard,
                        color = Color(0xFF2E7D32),
                        enabled = canPay,
                        isLoading = isCheckingOut,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp),
                        onClick = { onStartCardPayment("card") }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        QuickPayButton(
                            label = "Cash",
                            icon = Icons.Default.Payments,
                            color = Color(0xFF0277BD),
                            enabled = canPay,
                            isLoading = false,
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp),
                            onClick = { onCheckout("cash") }
                        )
                        QuickPayButton(
                            label = "Voucher",
                            icon = Icons.Default.CardGiftcard,
                            color = Color(0xFFEF6C00),
                            enabled = canPay,
                            isLoading = false,
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp),
                            onClick = onOpenVoucherDialog
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        QuickPayButton(
                            label = "PIX",
                            icon = Icons.Default.QrCode,
                            color = Color(0xFF00838F),
                            enabled = canPay,
                            isLoading = isCheckingOut,
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp),
                            onClick = { onCheckout("pix") }
                        )
                        QuickPayButton(
                            label = "Dinheiro",
                            icon = Icons.Default.Payments,
                            color = Color(0xFF2E7D32),
                            enabled = canPay,
                            isLoading = false,
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp),
                            onClick = { onCheckout("dinheiro") }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        QuickPayButton(
                            label = "Crédito",
                            icon = Icons.Default.CreditCard,
                            color = Color(0xFF0277BD),
                            enabled = canPay,
                            isLoading = false,
                            compact = true,
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp),
                            onClick = { onStartCardPayment("credito") }
                        )
                        QuickPayButton(
                            label = "Débito",
                            icon = Icons.Default.CreditCard,
                            color = Color(0xFF546E7A),
                            enabled = canPay,
                            isLoading = false,
                            compact = true,
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp),
                            onClick = { onStartCardPayment("debito") }
                        )
                        QuickPayButton(
                            label = "Voucher",
                            icon = Icons.Default.CardGiftcard,
                            color = Color(0xFFEF6C00),
                            enabled = canPay,
                            isLoading = false,
                            compact = true,
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp),
                            onClick = onOpenVoucherDialog
                        )
                    }
                }
            }
        }

        // CENTER COLUMN (0.56f): Dense EPOS tile grid + Drag & Drop Quick Board editor
        Column(
            modifier = Modifier
                .weight(0.56f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = sectionTitle,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = Color.White,
                        maxLines = 1
                    )
                    Text(
                        text = "${visibleProducts.size}",
                        fontSize = 12.sp,
                        color = Color.Gray
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isEditingBoard) {
                        Button(
                            onClick = onOpenManageQuickProducts,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                            Spacer(Modifier.width(4.dp))
                            Text(
                                t("+ Escolher Produtos", "+ Add / Remove"),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                        Button(
                            onClick = onToggleEditBoard,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp), tint = Color.White)
                            Spacer(Modifier.width(4.dp))
                            Text(
                                t("Concluir", "Done"),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = onOpenBarcodeDialog,
                            enabled = !isLookingUpBarcode,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, Color(0xFF00838F)),
                            modifier = Modifier.height(30.dp)
                        ) {
                            if (isLookingUpBarcode) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    strokeWidth = 2.dp,
                                    color = Color(0xFF4DD0E1)
                                )
                            } else {
                                Icon(
                                    Icons.Default.QrCodeScanner,
                                    contentDescription = null,
                                    tint = Color(0xFF4DD0E1),
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                            Text(
                                t("Scanner", "Scanner"),
                                fontSize = 12.sp,
                                color = Color(0xFF4DD0E1),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                        if (canEditBoard) {
                            OutlinedButton(
                                onClick = onToggleEditBoard,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, Color(0xFFFFB74D).copy(alpha = 0.7f)),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Icon(
                                    Icons.Default.Edit,
                                    contentDescription = null,
                                    tint = Color(0xFFFFB74D),
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    t("Editar Tela", "Edit Board"),
                                    fontSize = 12.sp,
                                    color = Color(0xFFFFB74D),
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            if (isEditingBoard) {
                Text(
                    text = t(
                        "Segure e arraste para mover • Toque no bloco para cor/cozinha",
                        "Hold & drag to reorder • Tap a tile for colour/kitchen"
                    ),
                    fontSize = 11.sp,
                    color = Color(0xFFFFB74D),
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }

            if (!lastScannedFeedback.isNullOrBlank()) {
                val bgColor = if (lastScannedWasMiss) Color(0xFFE65100) else Color(0xFF2E7D32)
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = bgColor.copy(alpha = 0.24f),
                    border = BorderStroke(1.dp, bgColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = lastScannedFeedback,
                            fontSize = 12.sp,
                            color = Color.White,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (lastScannedWasMiss) {
                                TextButton(
                                    onClick = {
                                        onClearScannedFeedback()
                                        onOpenItemClick()
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier.height(24.dp)
                                ) {
                                    Text(
                                        t("+ Manual", "+ Open Item"),
                                        fontSize = 11.sp,
                                        color = Color(0xFFFFD54F),
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            IconButton(
                                onClick = onClearScannedFeedback,
                                modifier = Modifier.size(20.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                            }
                        }
                    }
                }
            }

            if (isLoadingCatalog && catalogProducts.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color(0xFFFF6B35))
                }
            } else if (visibleProducts.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            Icons.Default.GridView,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.35f),
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = if (selectedCategoryId == null || isEditingBoard) {
                                t(
                                    "Nenhum produto fixado ainda na tela ★ Rápidos.",
                                    "No products pinned to ★ Quick Board yet."
                                )
                            } else {
                                t("Nenhum produto disponível nesta categoria.", "No products available in this category.")
                            },
                            color = Color.LightGray,
                            textAlign = TextAlign.Center,
                            fontSize = 13.sp
                        )
                        if ((selectedCategoryId == null || isEditingBoard) && canEditBoard) {
                            Button(
                                onClick = {
                                    if (!isEditingBoard) onToggleEditBoard()
                                    onOpenManageQuickProducts()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
                            ) {
                                Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, tint = Color.White)
                                Spacer(Modifier.width(6.dp))
                                Text(t("+ Escolher Produtos", "+ Choose Products"), color = Color.White)
                            }
                        } else if (selectedCategoryId == null) {
                            Button(
                                onClick = { onSelectCategory(QUICK_CATEGORY_ALL) },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
                            ) {
                                Text(t("Ver Todos os Produtos", "Show All Products"), color = Color.White)
                            }
                        }
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 104.dp),
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(visibleProducts, key = { it.id }) { product ->
                            val isDragging = draggingId == product.id
                            val tileModifier = Modifier
                                .zIndex(if (isDragging) 10f else 0f)
                                .graphicsLayer {
                                    if (isDragging) {
                                        translationX = dragOffset.x
                                        translationY = dragOffset.y
                                        scaleX = 1.06f
                                        scaleY = 1.06f
                                    }
                                }
                                .onGloballyPositioned { coords ->
                                    itemBounds[product.id] = coords.boundsInRoot()
                                }
                                .then(
                                    if (isEditingBoard) {
                                        Modifier.pointerInput(product.id, isEditingBoard) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = {
                                                    val startRect = itemBounds[product.id]
                                                    dragStartCenter = startRect?.center ?: Offset.Zero
                                                    draggingId = product.id
                                                    dragOffset = Offset.Zero
                                                },
                                                onDragEnd = {
                                                    draggingId = null
                                                    dragOffset = Offset.Zero
                                                    latestOnCommit()
                                                },
                                                onDragCancel = {
                                                    draggingId = null
                                                    dragOffset = Offset.Zero
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    dragOffset += dragAmount
                                                    val currentCenter = dragStartCenter + dragOffset
                                                    val currentList = latestVisible
                                                    val fromIdx = currentList.indexOfFirst { it.id == product.id }
                                                    if (fromIdx >= 0) {
                                                        val targetEntry = itemBounds.entries.firstOrNull { (otherId, rect) ->
                                                            otherId != product.id && rect.contains(currentCenter)
                                                        }
                                                        if (targetEntry != null) {
                                                            val toIdx = currentList.indexOfFirst { it.id == targetEntry.key }
                                                            if (toIdx >= 0 && toIdx != fromIdx) {
                                                                val newTargetRect = itemBounds[targetEntry.key]
                                                                latestOnReorder(fromIdx, toIdx)
                                                                if (newTargetRect != null) {
                                                                    val delta = newTargetRect.center - dragStartCenter
                                                                    dragStartCenter = newTargetRect.center
                                                                    dragOffset -= delta
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                    } else {
                                        Modifier
                                    }
                                )

                            QuickProductTile(
                                product = product,
                                isEditingBoard = isEditingBoard,
                                isDragging = isDragging,
                                currencyFormat = currencyFormat,
                                modifier = tileModifier,
                                onClick = { if (!isDragging) onProductTap(product) }
                            )
                        }
                    }
                }
            }
        }

        // RIGHT COLUMN (0.14f): Slim vertical category rail
        Surface(
            modifier = Modifier
                .weight(0.14f)
                .fillMaxHeight(),
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF1F1F1F),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item(key = "__quick__") {
                    CategoryRailButton(
                        label = t("★ Rápidos", "★ Quick"),
                        selected = isEditingBoard || selectedCategoryId == null,
                        enabled = true,
                        onClick = { onSelectCategory(null) }
                    )
                }
                item(key = QUICK_CATEGORY_ALL) {
                    CategoryRailButton(
                        label = t("Todos", "All"),
                        selected = !isEditingBoard && selectedCategoryId == QUICK_CATEGORY_ALL,
                        enabled = !isEditingBoard,
                        onClick = { onSelectCategory(QUICK_CATEGORY_ALL) }
                    )
                }
                items(catalogCategories, key = { it.id }) { category ->
                    CategoryRailButton(
                        label = category.nome,
                        selected = !isEditingBoard && selectedCategoryId == category.id,
                        enabled = !isEditingBoard,
                        onClick = { onSelectCategory(category.id) }
                    )
                }
            }
        }
    }

    if (showDiscountDialog) {
        QuickDiscountDialog(
            currentSubtotal = totals.subtotal,
            userProfile = userProfile,
            maxDiscountPercent = maxDiscountPercent,
            currencyFormat = currencyFormat,
            onDismiss = { showDiscountDialog = false },
            onApply = { pct ->
                onApplyDiscountPercent(pct)
                showDiscountDialog = false
            }
        )
    }
}

@Composable
private fun QuickCartLineRow(
    item: QuickTillCartItem,
    currencyFormat: NumberFormat,
    enabled: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp, horizontal = 2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(5.dp),
                color = Color(0xFF333333),
                modifier = Modifier
                    .size(24.dp)
                    .clickable(enabled = enabled, onClick = onDecrease)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Remove, contentDescription = "-", tint = Color.White, modifier = Modifier.size(14.dp))
                }
            }
            Text(
                text = "${item.quantidade}",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = Color.White,
                modifier = Modifier.widthIn(min = 18.dp),
                textAlign = TextAlign.Center
            )
            Surface(
                shape = RoundedCornerShape(5.dp),
                color = Color(0xFFFF6B35),
                modifier = Modifier
                    .size(24.dp)
                    .clickable(enabled = enabled, onClick = onIncrease)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Add, contentDescription = "+", tint = Color.White, modifier = Modifier.size(14.dp))
                }
            }
            Spacer(Modifier.width(2.dp))
            Text(
                text = item.nome,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = currencyFormat.format(item.subtotal),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF4CAF50)
            )
        }
        val extraInfo = buildString {
            if (item.itemAvulso) append(t("Avulso", "Open"))
            if (!item.variacoesResumo.isNullOrBlank()) {
                if (isNotEmpty()) append(" • ")
                append(item.variacoesResumo)
            }
        }
        if (extraInfo.isNotEmpty()) {
            Text(
                text = extraInfo,
                fontSize = 10.sp,
                color = Color(0xFFFFB74D),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 78.dp)
            )
        }
    }
}

@Composable
private fun QuickProductTile(
    product: ProdutoApi,
    isEditingBoard: Boolean,
    isDragging: Boolean,
    currencyFormat: NumberFormat,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val tileColor = parseTillTileColor(product.corBotaoCaixa, fallback = Color(0xFF37474F))
    val displayPrice = product.precoPromocional ?: product.preco
    val tileBorder = when {
        isDragging -> BorderStroke(2.5.dp, Color(0xFFFFD54F))
        isEditingBoard -> BorderStroke(1.5.dp, Color(0xFFFFD54F).copy(alpha = 0.85f))
        !product.disponivel -> BorderStroke(1.dp, Color.Red.copy(alpha = 0.6f))
        else -> BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = tileColor.copy(alpha = if (product.disponivel) 0.94f else 0.45f),
        border = tileBorder
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = product.nome,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 14.sp,
                    modifier = Modifier.weight(1f)
                )
                if (isEditingBoard) {
                    Icon(
                        Icons.Default.DragIndicator,
                        contentDescription = null,
                        tint = Color(0xFFFFD54F),
                        modifier = Modifier
                            .padding(start = 2.dp)
                            .size(14.dp)
                    )
                } else if (product.enviarCozinha) {
                    Icon(
                        Icons.Default.Restaurant,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier
                            .padding(start = 2.dp)
                            .size(12.dp)
                    )
                }
            }
            Text(
                text = currencyFormat.format(displayPrice),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White.copy(alpha = 0.95f)
            )
        }
    }
}

@Composable
private fun CategoryRailButton(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = when {
            selected -> Color(0xFFFF6B35)
            !enabled -> Color(0xFF263238).copy(alpha = 0.45f)
            else -> Color(0xFF263238)
        },
        border = if (selected) BorderStroke(1.dp, Color.White.copy(alpha = 0.4f)) else null
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (enabled) Color.White else Color.White.copy(alpha = 0.45f),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun QuickPayButton(
    label: String,
    icon: ImageVector,
    color: Color,
    enabled: Boolean,
    isLoading: Boolean,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = if (compact) 4.dp else 8.dp, vertical = 2.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = color,
            disabledContainerColor = color.copy(alpha = 0.30f)
        )
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = Color.White,
                strokeWidth = 2.dp
            )
        } else {
            Icon(
                icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(if (compact) 13.dp else 16.dp)
            )
            Spacer(Modifier.width(if (compact) 3.dp else 5.dp))
            Text(
                text = label,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 11.sp else 12.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
fun ManageQuickBoardProductsDialog(
    products: List<ProdutoApi>,
    categories: List<CategoriaApi>,
    currencyFormat: NumberFormat,
    onToggleProduct: (ProdutoApi, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var filterCatId by remember { mutableStateOf<String?>(null) }

    val filtered = remember(products, search, filterCatId) {
        val q = search.trim().lowercase()
        products
            .filter { p ->
                (filterCatId == null || p.categoriaId == filterCatId) &&
                    (q.isEmpty() || p.nome.lowercase().contains(q))
            }
            .sortedWith(compareByDescending<ProdutoApi> { it.atalhoCaixa }.thenBy { it.nome.lowercase() })
    }

    val pinnedCount = remember(products) { products.count { it.atalhoCaixa && it.disponivel } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .widthIn(max = 680.dp)
                .fillMaxHeight(0.84f),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF202020)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            t("Escolher Produtos da Tela ★ Rápidos", "Choose Products for ★ Quick Board"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = Color.White
                        )
                        Text(
                            t("$pinnedCount produto(s) selecionado(s)", "$pinnedCount product(s) pinned"),
                            fontSize = 12.sp,
                            color = Color(0xFFFFB74D)
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = null, tint = Color.Gray)
                    }
                }

                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text(t("Buscar produto...", "Search product...")) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = filterCatId == null,
                        onClick = { filterCatId = null },
                        label = { Text(t("Todas", "All"), fontSize = 12.sp) }
                    )
                    categories.forEach { cat ->
                        FilterChip(
                            selected = filterCatId == cat.id,
                            onClick = { filterCatId = cat.id },
                            label = { Text(cat.nome, fontSize = 12.sp) }
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filtered, key = { it.id }) { prod ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (prod.atalhoCaixa) Color(0xFFFF6B35).copy(alpha = 0.16f) else Color(0xFF2B2B2B),
                            border = if (prod.atalhoCaixa) BorderStroke(1.dp, Color(0xFFFF6B35).copy(alpha = 0.6f)) else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = prod.disponivel) {
                                    onToggleProduct(prod, !prod.atalhoCaixa)
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Checkbox(
                                    checked = prod.atalhoCaixa,
                                    enabled = prod.disponivel,
                                    onCheckedChange = { checked -> onToggleProduct(prod, checked) },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = Color(0xFFFF6B35),
                                        checkmarkColor = Color.White
                                    )
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        prod.nome,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        color = if (prod.disponivel) Color.White else Color.Gray
                                    )
                                    Text(
                                        text = (prod.categoriaNome ?: "") + if (!prod.disponivel) t(" • Indisponível", " • Unavailable") else "",
                                        fontSize = 11.sp,
                                        color = Color.LightGray
                                    )
                                }
                                Text(
                                    text = currencyFormat.format(prod.precoPromocional ?: prod.preco),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = Color(0xFF4CAF50)
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.End),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32))
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                    Spacer(Modifier.width(6.dp))
                    Text(t("Concluir", "Done"), color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun OpenItemDialog(
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onAdd: (price: Double, description: String, sendToKitchen: Boolean) -> Unit
) {
    var inputText by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var sendToKitchen by remember { mutableStateOf(false) }

    val parsedAmount = inputText.toDoubleOrNull() ?: 0.0

    fun appendKey(key: String) {
        when (key) {
            "C" -> inputText = ""
            "DEL" -> if (inputText.isNotEmpty()) inputText = inputText.dropLast(1)
            "." -> if (!inputText.contains(".")) {
                inputText = if (inputText.isEmpty()) "0." else "$inputText."
            }
            else -> {
                val dotIndex = inputText.indexOf('.')
                if (dotIndex >= 0 && inputText.length - dotIndex > 2) return
                if (inputText.length >= 8) return
                inputText = if (inputText == "0" && key != ".") key else inputText + key
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .widthIn(max = 460.dp),
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFF222222)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        t("Valor Manual (Open Item)", "Open Item (Manual Price)"),
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = Color.White
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = null, tint = Color.Gray)
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF141414),
                    border = BorderStroke(1.dp, Color(0xFFFF6B35).copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(currencySymbol(), fontSize = 20.sp, color = Color.Gray)
                        Text(
                            text = if (inputText.isEmpty()) "0.00" else inputText,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (parsedAmount > 0) Color(0xFF4CAF50) else Color.White
                        )
                    }
                }

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    placeholder = { Text(t("Item Avulso (opcional)", "Open Item (optional)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                val rows = listOf(
                    listOf("7", "8", "9"),
                    listOf("4", "5", "6"),
                    listOf("1", "2", "3"),
                    listOf(".", "0", "DEL")
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rows.forEach { rowKeys ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowKeys.forEach { key ->
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(52.dp)
                                        .clickable { appendKey(key) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color(0xFF2E2E2E)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        if (key == "DEL") {
                                            Icon(
                                                Icons.AutoMirrored.Filled.Backspace,
                                                contentDescription = t("Apagar", "Backspace"),
                                                tint = Color.White
                                            )
                                        } else {
                                            Text(
                                                text = key,
                                                fontSize = 22.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        t("Enviar para Cozinha (KDS)", "Send to Kitchen (KDS)"),
                        fontSize = 13.sp,
                        color = Color.White
                    )
                    Switch(
                        checked = sendToKitchen,
                        onCheckedChange = { sendToKitchen = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Color(0xFFFF6B35)
                        )
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { appendKey("C") },
                        modifier = Modifier
                            .weight(0.35f)
                            .height(48.dp)
                    ) {
                        Text("C", fontWeight = FontWeight.Bold, color = Color.LightGray)
                    }
                    Button(
                        onClick = { onAdd(parsedAmount, description, sendToKitchen) },
                        enabled = parsedAmount > 0.0,
                        modifier = Modifier
                            .weight(0.65f)
                            .height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
                    ) {
                        Text(
                            t("Adicionar", "Add") + if (parsedAmount > 0) " ${currencyFormat.format(parsedAmount)}" else "",
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun QuickVariationPickerDialog(
    product: ProdutoApi,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onConfirm: (List<VariacaoRequest>) -> Unit
) {
    val activeGroups = remember(product.id) {
        product.variacoes
            .filter { it.ativa && it.opcoes.any { o -> o.disponivel } }
            .sortedBy { it.ordemExibicao }
    }
    val selections = remember(product.id) {
        mutableStateMapOf<String, List<String>>()
    }

    val missingRequired = activeGroups.any { g ->
        g.obrigatorio && selections[g.id].isNullOrEmpty()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(product.nome, fontWeight = FontWeight.Bold, color = Color.White)
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                activeGroups.forEach { group ->
                    val isMulti = group.tipo.equals("check", ignoreCase = true)
                    val chosenIds = selections[group.id].orEmpty()
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                group.nomeVariacao,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                color = Color.White
                            )
                            if (group.obrigatorio) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    t("Obrigatório", "Required"),
                                    fontSize = 10.sp,
                                    color = Color(0xFFFFB74D)
                                )
                            }
                        }
                        group.opcoes
                            .filter { it.disponivel }
                            .sortedBy { it.ordemExibicao }
                            .forEach { opt ->
                                val checked = opt.id in chosenIds
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selections[group.id] = if (isMulti) {
                                                if (checked) chosenIds - opt.id else chosenIds + opt.id
                                            } else {
                                                listOf(opt.id)
                                            }
                                        },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (checked) Color(0xFFFF6B35).copy(alpha = 0.25f) else Color(0xFF2B2B2B),
                                    border = if (checked) BorderStroke(1.dp, Color(0xFFFF6B35)) else null
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(opt.nomeOpcao, color = Color.White, fontSize = 13.sp)
                                        if (opt.precoAdicional > 0.0) {
                                            Text(
                                                "+${currencyFormat.format(opt.precoAdicional)}",
                                                color = Color(0xFF81C784),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val result = activeGroups.flatMap { g ->
                        val ids = selections[g.id].orEmpty()
                        g.opcoes.filter { it.id in ids }.map { opt ->
                            VariacaoRequest(
                                opcaoId = opt.id,
                                nomeVariacao = g.nomeVariacao,
                                nomeOpcao = opt.nomeOpcao,
                                precoAdicional = opt.precoAdicional
                            )
                        }
                    }
                    onConfirm(result)
                },
                enabled = !missingRequired,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) {
                Text(t("Adicionar", "Add"), color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(t("Cancelar", "Cancel"), color = Color.Gray)
            }
        }
    )
}

@Composable
fun EditTillTileDialog(
    product: ProdutoApi,
    onDismiss: () -> Unit,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onSave: (atalhoCaixa: Boolean, corBotaoCaixa: String?, ordemCaixa: Int, enviarCozinha: Boolean) -> Unit
) {
    var selectedColor by remember(product.id) { mutableStateOf(product.corBotaoCaixa ?: TILL_TILE_PALETTE.first()) }
    var sendToKitchen by remember(product.id) { mutableStateOf(product.enviarCozinha) }

    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = Color.White,
        checkedTrackColor = Color(0xFFFF6B35)
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                product.nome,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                color = Color.White
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(t("Cor do Botão", "Button Colour"), fontSize = 12.sp, color = Color.LightGray)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TILL_TILE_PALETTE.forEach { hex ->
                        val swatch = parseTillTileColor(hex)
                        val selected = selectedColor.equals(hex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(swatch)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) Color.White else Color.White.copy(alpha = 0.25f),
                                    shape = CircleShape
                                )
                                .clickable { selectedColor = hex },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onMoveLeft,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(t("Mover Esq.", "Move Left"), fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = onMoveRight,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Text(t("Mover Dir.", "Move Right"), fontSize = 12.sp)
                        Icon(Icons.Default.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(t("Enviar para Cozinha (KDS)", "Send to Kitchen (KDS)"), color = Color.White, fontSize = 13.sp)
                    Switch(checked = sendToKitchen, onCheckedChange = { sendToKitchen = it }, colors = switchColors)
                }

                TextButton(
                    onClick = { onSave(false, selectedColor, product.ordemCaixa, sendToKitchen) },
                    modifier = Modifier.align(Alignment.Start),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = Color(0xFFEF5350), modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(t("Remover da Tela Rápida", "Remove from Quick Board"), color = Color(0xFFEF5350), fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(true, selectedColor, product.ordemCaixa, sendToKitchen) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) {
                Text(t("Salvar", "Save"), color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(t("Cancelar", "Cancel"), color = Color.Gray)
            }
        }
    )
}

@Composable
private fun QuickDiscountDialog(
    currentSubtotal: Double,
    userProfile: String,
    maxDiscountPercent: Double,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onApply: (Double) -> Unit
) {
    var percentText by remember { mutableStateOf("") }
    val limit = if (userProfile == "caixa") maxDiscountPercent else 100.0
    val parsedPct = percentText.replace(',', '.').toDoubleOrNull() ?: 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(t("Desconto Rápido", "Quick Discount"), fontWeight = FontWeight.Bold, color = Color.White)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    t(
                        "Subtotal: ${currencyFormat.format(currentSubtotal)} • Limite: ${String.format(Locale.US, "%.0f", limit)}%",
                        "Subtotal: ${currencyFormat.format(currentSubtotal)} • Limit: ${String.format(Locale.US, "%.0f", limit)}%"
                    ),
                    fontSize = 12.sp,
                    color = Color.LightGray
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 5, 10, 15).forEach { pct ->
                        if (pct <= limit) {
                            FilterChip(
                                selected = false,
                                onClick = { onApply(pct.toDouble()) },
                                label = { Text(if (pct == 0) t("Sem desc.", "None") else "$pct%") }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = percentText,
                    onValueChange = { percentText = it.filter { c -> c.isDigit() || c == '.' || c == ',' } },
                    label = { Text(t("Percentual (%)", "Percent (%)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onApply(parsedPct) },
                enabled = parsedPct in 0.0..limit,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) {
                Text(t("Aplicar", "Apply"), color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(t("Cancelar", "Cancel"), color = Color.Gray)
            }
        }
    )
}

@Composable
fun BarcodeManualInputDialog(
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit
) {
    var code by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = Color(0xFF4DD0E1))
                Text(t("Ler / Digitar Código", "Scan / Enter Barcode"), fontWeight = FontWeight.Bold, color = Color.White)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filter { ch -> ch.code >= 32 }.take(64) },
                    label = { Text(t("Código de barras", "Barcode")) },
                    placeholder = { Text("5449000000996") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { if (code.trim().length >= 3) onSubmit(code) }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = t(
                        "Dica: com leitor USB/Bluetooth ou teclado no emulador, basta bipar/digitar direto na tela e apertar Enter.",
                        "Tip: with a USB/Bluetooth scanner or emulator keyboard, simply scan directly on screen + Enter."
                    ),
                    fontSize = 11.sp,
                    color = Color.LightGray
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(code) },
                enabled = code.trim().length >= 3,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00838F))
            ) {
                Text(t("Buscar e Adicionar", "Lookup & Add"), color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(t("Cancelar", "Cancel"), color = Color.Gray)
            }
        }
    )
}

@Composable
fun QuickVoucherDialog(
    remainingAmount: Double,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onApply: (amount: Double, note: String?) -> Unit
) {
    val appLocale = LocalAppLocale.current
    var amountText by remember(remainingAmount) {
        mutableStateOf(String.format(Locale.US, "%.2f", remainingAmount))
    }
    var note by remember { mutableStateOf("") }
    val parsedAmount = amountText.replace(',', '.').toDoubleOrNull() ?: 0.0
    val presetValues = if (appLocale.isUk) listOf(3.0, 5.0, 10.0) else listOf(10.0, 20.0, 50.0)
    val reasonChips = if (appLocale.isEnglish) listOf("Promo", "Student", "Staff") else listOf("Cortesia", "Promoção", "Equipe")
    val settlesAll = parsedAmount >= remainingAmount - 0.009
    val leftAfter = (remainingAmount - parsedAmount).coerceAtLeast(0.0)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.CardGiftcard, contentDescription = null, tint = Color(0xFFFFB74D))
                Text(t("Aplicar Voucher", "Apply Voucher"), fontWeight = FontWeight.Bold, color = Color.White)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    t(
                        "Restante a pagar: ${currencyFormat.format(remainingAmount)}",
                        "Balance due: ${currencyFormat.format(remainingAmount)}"
                    ),
                    fontSize = 13.sp,
                    color = Color.LightGray,
                    fontWeight = FontWeight.Medium
                )
                Button(
                    onClick = { onApply(remainingAmount, note.ifBlank { "100%" }) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF6C00))
                ) {
                    Text(
                        t("Cobrir Total (100% Grátis)", "Cover Full Balance (Free)"),
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    presetValues.forEach { preset ->
                        FilterChip(
                            selected = false,
                            onClick = { amountText = String.format(Locale.US, "%.2f", preset) },
                            label = { Text(currencyFormat.format(preset), fontSize = 12.sp) }
                        )
                    }
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it.filter { c -> c.isDigit() || c == '.' || c == ',' } },
                    label = { Text(t("Valor do Voucher (${currencySymbol()})", "Voucher Amount (${currencySymbol()})")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    reasonChips.forEach { label ->
                        FilterChip(
                            selected = note == label,
                            onClick = { note = label },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(t("Observação / Código (opcional)", "Note / Code (optional)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onApply(parsedAmount, note) },
                enabled = parsedAmount > 0.0,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
            ) {
                Text(
                    text = if (settlesAll) {
                        t("Quitar com Voucher", "Settle with Voucher")
                    } else {
                        t(
                            "Aplicar (restará ${currencyFormat.format(leftAfter)})",
                            "Apply (${currencyFormat.format(leftAfter)} left)"
                        )
                    },
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(t("Cancelar", "Cancel"), color = Color.Gray)
            }
        }
    )
}

@Composable
fun QuickCardTerminalDialog(
    paymentMethod: String,
    amount: Double,
    terminalProvider: String,
    terminalId: String,
    currencyFormat: NumberFormat,
    isProcessing: Boolean,
    onConfirmApproved: () -> Unit,
    onCancel: () -> Unit
) {
    val isDemo = terminalProvider.isBlank() || terminalProvider.equals("demo_contactless", ignoreCase = true)
    val providerLabel = when (terminalProvider.trim().lowercase()) {
        "dojo" -> "Dojo Terminal"
        "stripe_terminal" -> "Stripe Terminal"
        "sumup" -> "SumUp Terminal"
        else -> t("Maquininha Contactless (Demo)", "Contactless Terminal (Demo)")
    }
    val methodLabel = AppLocaleManager.paymentMethodLabel(paymentMethod)

    Dialog(
        onDismissRequest = { if (!isProcessing) onCancel() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .widthIn(max = 440.dp),
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFF222222)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (isDemo) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color(0xFFEF6C00).copy(alpha = 0.25f),
                        border = BorderStroke(1.dp, Color(0xFFEF6C00))
                    ) {
                        Text(
                            text = t("MODO DEMO", "DEMO MODE"),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFFFB74D),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                }
                Icon(
                    Icons.Default.Contactless,
                    contentDescription = null,
                    tint = Color(0xFF4CAF50),
                    modifier = Modifier.size(52.dp)
                )
                Text(
                    text = methodLabel,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFF00838F).copy(alpha = 0.25f)
                ) {
                    Text(
                        text = providerLabel + if (terminalId.isNotBlank()) " • $terminalId" else "",
                        fontSize = 12.sp,
                        color = Color(0xFF4DD0E1),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Text(
                    text = currencyFormat.format(amount),
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF4CAF50)
                )
                if (isDemo) {
                    Text(
                        text = t(
                            "Em produção com maquininha integrada, o valor vai automático e a própria operadora aprova ou recusa — o atendente nunca aprova manualmente.",
                            "In production with an integrated reader, the amount is sent automatically and the terminal approves or declines — staff never approve manually."
                        ),
                        fontSize = 12.sp,
                        color = Color.LightGray,
                        textAlign = TextAlign.Center
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onCancel,
                            enabled = !isProcessing,
                            modifier = Modifier
                                .weight(0.35f)
                                .height(46.dp)
                        ) {
                            Text(t("Cancelar", "Cancel"), color = Color.LightGray)
                        }
                        Button(
                            onClick = onConfirmApproved,
                            enabled = !isProcessing,
                            modifier = Modifier
                                .weight(0.65f)
                                .height(46.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF6C00))
                        ) {
                            if (isProcessing) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                            } else {
                                Text(
                                    t("[DEMO] Simular Aprovação", "[DEMO] Simulate Approval"),
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color(0xFF4CAF50)
                        )
                        Text(
                            text = t(
                                "Valor enviado — aguardando resposta automática da maquininha...",
                                "Amount sent — waiting for automatic card reader response..."
                            ),
                            fontSize = 12.sp,
                            color = Color.LightGray
                        )
                    }
                    OutlinedButton(
                        onClick = onCancel,
                        enabled = !isProcessing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        Text(t("Cancelar Cobrança", "Cancel Charge"), color = Color.LightGray)
                    }
                    TextButton(
                        onClick = onConfirmApproved,
                        enabled = !isProcessing,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text(
                            t("Confirmar venda avulsa (maquininha sem integração)", "Confirm standalone receipt"),
                            fontSize = 11.sp,
                            color = Color.Gray
                        )
                    }
                }
            }
        }
    }
}
