package com.menupro.mesadigital.ui.mesa

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Fastfood
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.menupro.mesadigital.data.model.Product
import com.menupro.mesadigital.ui.i18n.CustomerBrLanguageToggle
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.dietaryTagOption
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.kioskColor
import com.menupro.mesadigital.ui.i18n.kioskOnColor
import com.menupro.mesadigital.ui.i18n.t

private val KioskCanvas = Color(0xFFF8F9FA)
private val KioskInk = Color(0xFF18181B)
private val KioskMuted = Color(0xFF64748B)
private val KioskBorder = Color(0xFFE5E7EB)
private val KioskDanger = Color(0xFFDC2626)

@Composable
fun KioskMenuExperience(
    products: List<Product>,
    categories: List<String>,
    selectedCategory: String?,
    onSelectCategory: (String?) -> Unit,
    isLoading: Boolean,
    menuError: String?,
    onRetryLoad: () -> Unit,
    cartItemCount: Int,
    cartTotal: Double,
    orderType: String,
    productQuantities: Map<String, Int>,
    onToggleOrderType: (String) -> Unit,
    showLoyaltyButton: Boolean,
    onOpenLoyalty: () -> Unit,
    onProductClick: (Product) -> Unit,
    onViewCart: () -> Unit,
    onCancelAndReset: () -> Unit,
    onHeaderSecretTap: () -> Unit
) {
    val appLocale = LocalAppLocale.current
    val brandAccent = kioskColor(appLocale.totemCorDestaque, "#EA580C")
    val onBrandAccent = kioskOnColor(appLocale.totemCorDestaque, "#EA580C")
    val ctaColor = kioskColor(appLocale.totemCorBotaoPrincipal, "#15803D")
    val onCtaColor = kioskOnColor(appLocale.totemCorBotaoPrincipal, "#15803D")

    val sidebarTabs = remember(
        products,
        categories,
        appLocale.totemMostrarAbaDestaque,
        appLocale.totemNomeAbaDestaque,
        appLocale.isEnglish
    ) {
        resolveKioskSidebarTabs(
            products = products,
            categories = categories,
            showFeaturedTab = appLocale.totemMostrarAbaDestaque,
            customFeaturedLabel = appLocale.totemNomeAbaDestaque,
            isEnglish = appLocale.isEnglish
        )
    }

    val activeTab = sidebarTabs.firstOrNull { it.id == selectedCategory } ?: sidebarTabs.firstOrNull()
    val filteredProducts = remember(products, activeTab) {
        when {
            activeTab == null -> emptyList()
            activeTab.isFeatured -> products.filter { it.featured }
            else -> products.filter { it.category == activeTab.id }
        }
    }

    var showCancelConfirm by remember { mutableStateOf(false) }

    if (showCancelConfirm) {
        AlertDialog(
            onDismissRequest = { showCancelConfirm = false },
            containerColor = Color.White,
            title = {
                Text(
                    t("Cancelar pedido?", "Cancel order?"),
                    color = KioskInk,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    t(
                        "Todos os itens do seu carrinho serão removidos.",
                        "All items in your basket will be removed."
                    ),
                    color = KioskMuted
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCancelConfirm = false
                        onCancelAndReset()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = KioskDanger)
                ) {
                    Text(t("Sim, cancelar", "Yes, cancel"), color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCancelConfirm = false }) {
                    Text(t("Continuar pedindo", "Keep ordering"), color = KioskInk)
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KioskCanvas)
    ) {
        // Optional Top Promotional Banner
        if (appLocale.totemMostrarBannerTopo && appLocale.totemTextoBannerTopo.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(brandAccent)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.LocalOffer,
                        contentDescription = null,
                        tint = onBrandAccent,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = appLocale.totemTextoBannerTopo.uppercase(),
                        color = onBrandAccent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Clean white top header
        Surface(
            color = Color.White,
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (appLocale.totemMostrarBannerTopo && appLocale.totemTextoBannerTopo.isNotBlank()) {
                            Modifier
                        } else {
                            Modifier.statusBarsPadding()
                        }
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onHeaderSecretTap),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (appLocale.totemLogoUrl.isNotBlank()) {
                        AsyncImage(
                            model = appLocale.totemLogoUrl,
                            contentDescription = appLocale.nomeEstabelecimento,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(brandAccent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Restaurant,
                                contentDescription = null,
                                tint = brandAccent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Text(
                        text = appLocale.nomeEstabelecimento,
                        color = KioskInk,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Quick Eat In / Takeaway toggle pill
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color(0xFFF1F5F9),
                        border = BorderStroke(1.dp, KioskBorder)
                    ) {
                        Row(modifier = Modifier.padding(2.dp)) {
                            OrderTypeMiniChip(
                                label = t("Aqui", "Eat In"),
                                selected = orderType != "para_levar",
                                accent = brandAccent,
                                onAccent = onBrandAccent,
                                onClick = { onToggleOrderType("mesa") }
                            )
                            OrderTypeMiniChip(
                                label = t("Viagem", "Takeaway"),
                                selected = orderType == "para_levar",
                                accent = brandAccent,
                                onAccent = onBrandAccent,
                                onClick = { onToggleOrderType("para_levar") }
                            )
                        }
                    }

                    if (showLoyaltyButton) {
                        IconButton(onClick = onOpenLoyalty, modifier = Modifier.size(36.dp)) {
                            Icon(
                                Icons.Default.CardGiftcard,
                                contentDescription = t("Fidelidade", "Loyalty"),
                                tint = brandAccent
                            )
                        }
                    }

                    CustomerBrLanguageToggle()
                }
            }
        }

        HorizontalDivider(color = KioskBorder, thickness = 1.dp)

        // Main 2-zone vertical menu: Left Category Rail + Right Product Grid
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val isPortraitWidth = maxWidth < 800.dp
            val railWidth = if (isPortraitWidth) 94.dp else 136.dp
            val gridColumns = when {
                maxWidth < 420.dp -> GridCells.Fixed(2)
                isPortraitWidth -> GridCells.Fixed(3)
                else -> GridCells.Adaptive(172.dp)
            }

            Row(modifier = Modifier.fillMaxSize()) {
                // Left slim category sidebar
                Surface(
                    color = Color.White,
                    modifier = Modifier
                        .width(railWidth)
                        .fillMaxHeight()
                ) {
                    LazyColumn(
                        contentPadding = PaddingValues(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(sidebarTabs, key = { it.id }) { tab ->
                            KioskCategoryRailItem(
                                label = tab.label,
                                imageUrl = tab.imageUrl,
                                isFeatured = tab.isFeatured,
                                selected = activeTab?.id == tab.id,
                                accent = brandAccent,
                                onClick = { onSelectCategory(tab.id) }
                            )
                        }
                    }
                }

                VerticalDivider(color = KioskBorder, thickness = 1.dp)

                // Right clean product grid
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(KioskCanvas)
                ) {
                    when {
                        isLoading && products.isEmpty() -> {
                            CircularProgressIndicator(
                                color = brandAccent,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        }
                        menuError != null && products.isEmpty() -> {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(menuError, color = KioskDanger, textAlign = TextAlign.Center)
                                Button(
                                    onClick = onRetryLoad,
                                    colors = ButtonDefaults.buttonColors(containerColor = brandAccent)
                                ) {
                                    Text(t("Tentar novamente", "Try again"), color = Color.White)
                                }
                            }
                        }
                        else -> {
                            Column(modifier = Modifier.fillMaxSize()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = activeTab?.label ?: t("Cardápio", "Menu"),
                                        color = KioskInk,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = t(
                                            "${filteredProducts.size} itens",
                                            "${filteredProducts.size} items"
                                        ),
                                        color = KioskMuted,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                LazyVerticalGrid(
                                    columns = gridColumns,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 18.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    items(filteredProducts, key = { it.id }) { product ->
                                        KioskProductCard(
                                            product = product,
                                            quantityInCart = productQuantities[product.id] ?: 0,
                                            accent = brandAccent,
                                            onAccent = onBrandAccent,
                                            onClick = { onProductClick(product) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Sticky bottom order summary bar
        HorizontalDivider(color = KioskBorder, thickness = 1.dp)
        Surface(
            color = Color.White,
            shadowElevation = 12.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (orderType == "para_levar") {
                            t("MEU PEDIDO • PARA VIAGEM", "MY ORDER • TAKEAWAY")
                        } else {
                            t("MEU PEDIDO • COMER AQUI", "MY ORDER • EAT IN")
                        },
                        color = KioskMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                    Text(
                        text = if (cartItemCount > 0) {
                            t(
                                "$cartItemCount ${if (cartItemCount == 1) "item" else "itens"} • ${formatMoney(cartTotal)}",
                                "$cartItemCount ${if (cartItemCount == 1) "item" else "items"} • ${formatMoney(cartTotal)}"
                            )
                        } else {
                            t("Seu carrinho está vazio", "Your order is empty")
                        },
                        color = KioskInk,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            if (cartItemCount > 0) showCancelConfirm = true else onCancelAndReset()
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, KioskDanger.copy(alpha = 0.65f)),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text(
                            t("Cancelar", "Cancel"),
                            color = KioskDanger,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }

                    Button(
                        onClick = onViewCart,
                        enabled = cartItemCount > 0,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ctaColor,
                            disabledContainerColor = Color(0xFFCBD5E1)
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(
                            Icons.Default.ShoppingCart,
                            contentDescription = null,
                            tint = onCtaColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            t("Ver Pedido e Pagar", "View Order & Pay"),
                            color = onCtaColor,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OrderTypeMiniChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onAccent: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) accent else Color.Transparent,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            color = if (selected) onAccent else KioskMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun KioskCategoryRailItem(
    label: String,
    imageUrl: String?,
    isFeatured: Boolean,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) accent.copy(alpha = 0.08f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(44.dp)
                .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                .background(if (selected) accent else Color.Transparent)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Surface(
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(12.dp),
                color = if (selected) accent.copy(alpha = 0.14f) else Color(0xFFF1F5F9),
                border = if (selected) BorderStroke(1.5.dp, accent) else null
            ) {
                when {
                    isFeatured && imageUrl.isNullOrBlank() -> Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.Star,
                            contentDescription = null,
                            tint = if (selected) accent else Color(0xFFD97706),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    !imageUrl.isNullOrBlank() -> AsyncImage(
                        model = imageUrl,
                        contentDescription = label,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    else -> Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.Fastfood,
                            contentDescription = null,
                            tint = if (selected) accent else KioskMuted,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
            Text(
                text = label,
                color = if (selected) accent else KioskInk,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                lineHeight = 13.sp,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KioskProductCard(
    product: Product,
    quantityInCart: Int,
    accent: Color,
    onAccent: Color,
    onClick: () -> Unit
) {
    val hasPromo = product.originalPrice != null && product.originalPrice > product.price
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        shadowElevation = 2.dp,
        border = BorderStroke(
            width = if (quantityInCart > 0) 2.dp else 1.dp,
            color = if (quantityInCart > 0) accent else KioskBorder
        )
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFFF1F5F9))
            ) {
                if (!product.imageUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = product.imageUrl,
                        contentDescription = product.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Fastfood,
                        contentDescription = null,
                        tint = Color(0xFF94A3B8),
                        modifier = Modifier
                            .size(34.dp)
                            .align(Alignment.Center)
                    )
                }

                if (hasPromo) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp),
                        shape = RoundedCornerShape(6.dp),
                        color = accent
                    ) {
                        Text(
                            text = t("PROMO", "OFFER"),
                            color = onAccent,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                if (quantityInCart > 0) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp),
                        shape = CircleShape,
                        color = accent,
                        shadowElevation = 3.dp
                    ) {
                        Text(
                            text = "×$quantityInCart",
                            color = onAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(7.dp))

            Text(
                text = product.name,
                color = KioskInk,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.height(32.dp)
            )

            Spacer(Modifier.height(3.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = formatMoney(product.price),
                        color = KioskInk,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    if (hasPromo) {
                        Text(
                            text = formatMoney(product.originalPrice!!),
                            color = KioskMuted,
                            fontSize = 11.sp,
                            textDecoration = TextDecoration.LineThrough
                        )
                    }
                }
                if (product.allergens.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Default.WarningAmber,
                        contentDescription = t("Contém alérgenos", "Contains allergens"),
                        tint = Color(0xFFD97706),
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            if (product.dietaryTags.isNotEmpty() || (product.calories != null && product.calories > 0)) {
                Spacer(Modifier.height(4.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    product.dietaryTags.mapNotNull(::dietaryTagOption).forEach { tag ->
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = Color(0xFFDCFCE7)
                        ) {
                            Text(
                                text = tag.shortCode,
                                color = Color(0xFF166534),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    if (product.calories != null && product.calories > 0) {
                        Text(
                            text = "${product.calories} kcal",
                            color = KioskMuted,
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }
    }
}

