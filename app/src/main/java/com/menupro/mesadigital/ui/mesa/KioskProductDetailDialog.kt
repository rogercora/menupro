package com.menupro.mesadigital.ui.mesa

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fastfood
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.menupro.mesadigital.data.model.Product
import com.menupro.mesadigital.data.model.SelectedVariation
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.allergenLabel
import com.menupro.mesadigital.ui.i18n.dietaryTagOption
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.kioskColor
import com.menupro.mesadigital.ui.i18n.kioskOnColor
import com.menupro.mesadigital.ui.i18n.t

private val DetailInk = Color(0xFF18181B)
private val DetailMuted = Color(0xFF64748B)
private val DetailBorder = Color(0xFFE5E7EB)
private val DetailSurfaceSoft = Color(0xFFF8F9FA)
private val DetailAllergenBg = Color(0xFFFFFBEB)
private val DetailAllergenBorder = Color(0xFFD97706)
private val DetailAllergenInk = Color(0xFF92400E)
private val DetailRemoveBg = Color(0xFFFEF2F2)
private val DetailRemoveInk = Color(0xFFDC2626)

/**
 * Light-mode McDonald's-style product detail & customization modal for the Self-Order Kiosk.
 * Shows photo, calories, dietary tags, UK FSA 14 allergens, 1-tap ingredient removals,
 * extras/variations, notes, quantity stepper, and a sticky "Add to Basket" CTA.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KioskProductDetailDialog(
    product: Product,
    onDismiss: () -> Unit,
    onConfirm: (quantity: Int, notes: String?, selectedVariations: List<SelectedVariation>) -> Unit
) {
    val appLocale = LocalAppLocale.current
    val isEnglish = appLocale.isEnglish
    val brandAccent = kioskColor(appLocale.totemCorDestaque, "#EA580C")
    val onBrandAccent = kioskOnColor(appLocale.totemCorDestaque, "#EA580C")
    val ctaColor = kioskColor(appLocale.totemCorBotaoPrincipal, "#15803D")
    val onCtaColor = kioskOnColor(appLocale.totemCorBotaoPrincipal, "#15803D")

    var quantity by remember(product.id) { mutableIntStateOf(1) }
    var freeNote by remember(product.id) { mutableStateOf("") }
    var removedIngredients by remember(product.id) { mutableStateOf<Set<String>>(emptySet()) }
    val selections = remember(product.id) { mutableStateMapOf<String, Set<String>>() }

    val availableVariations = remember(product.variations) {
        product.variations.filter { v -> v.options.any { it.available } }
    }
    val missingRequired = availableVariations.firstOrNull { v ->
        v.required && selections[v.id].isNullOrEmpty()
    }
    val selectedList = availableVariations.flatMap { v ->
        val chosenIds = selections[v.id].orEmpty()
        v.options.filter { it.id in chosenIds }.map { opt ->
            SelectedVariation(
                variationName = v.name,
                optionName = opt.name,
                additionalPrice = opt.additionalPrice,
                optionId = opt.id
            )
        }
    }

    val unitTotal = product.price + selectedList.sumOf { it.additionalPrice }
    val grandTotal = unitTotal * quantity

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth(0.92f)
                .heightIn(max = 720.dp),
            shape = RoundedCornerShape(24.dp),
            color = Color.White,
            shadowElevation = 20.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Hero photo & floating close button
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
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
                                .size(64.dp)
                                .align(Alignment.Center)
                        )
                    }

                    if (product.originalPrice != null && product.originalPrice > product.price) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(14.dp),
                            shape = RoundedCornerShape(10.dp),
                            color = brandAccent
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Default.LocalOffer,
                                    contentDescription = null,
                                    tint = onBrandAccent,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = t("PROMOÇÃO", "SPECIAL OFFER"),
                                    color = onBrandAccent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp)
                            .size(40.dp)
                            .clickable(onClick = onDismiss),
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.94f),
                        shadowElevation = 4.dp
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = t("Fechar", "Close"),
                                tint = DetailInk
                            )
                        }
                    }
                }

                // Scrollable detail content
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Title, Price, Calories & Dietary Tags
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = product.name,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Black,
                                color = DetailInk
                            )
                            if (product.calories != null && product.calories > 0 || product.dietaryTags.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    product.dietaryTags.mapNotNull(::dietaryTagOption).forEach { tag ->
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = Color(0xFFDCFCE7)
                                        ) {
                                            Text(
                                                text = if (isEnglish) tag.labelEn else tag.labelPt,
                                                color = Color(0xFF166534),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                    if (product.calories != null && product.calories > 0) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = Color(0xFFF1F5F9)
                                        ) {
                                            Text(
                                                text = "${product.calories} kcal",
                                                color = DetailMuted,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.width(12.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            if (product.originalPrice != null && product.originalPrice > product.price) {
                                Text(
                                    text = formatMoney(product.originalPrice),
                                    fontSize = 13.sp,
                                    color = DetailMuted,
                                    textDecoration = TextDecoration.LineThrough
                                )
                            }
                            Text(
                                text = formatMoney(product.price),
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Black,
                                color = DetailInk
                            )
                        }
                    }

                    if (product.description.isNotBlank()) {
                        Text(
                            text = product.description,
                            fontSize = 14.sp,
                            color = DetailMuted,
                            lineHeight = 20.sp
                        )
                    }

                    // Ingredients block
                    if (product.ingredients.isNotBlank()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = DetailSurfaceSoft,
                            border = BorderStroke(1.dp, DetailBorder)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = t("Ingredientes", "Ingredients"),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = DetailInk
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = product.ingredients,
                                    fontSize = 13.sp,
                                    color = DetailMuted,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                    }

                    // UK FSA 14 Allergens warning block
                    if (product.allergens.isNotEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = DetailAllergenBg,
                            border = BorderStroke(1.dp, DetailAllergenBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        Icons.Default.WarningAmber,
                                        contentDescription = null,
                                        tint = DetailAllergenBorder,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = t("Contém Alérgenos (FSA)", "Contains Allergens (UK FSA)"),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = DetailAllergenInk
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    product.allergens.forEach { code ->
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = Color.White,
                                            border = BorderStroke(1.dp, DetailAllergenBorder.copy(alpha = 0.55f))
                                        ) {
                                            Text(
                                                text = allergenLabel(code, isEnglish),
                                                color = DetailAllergenInk,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            text = t(
                                "Dúvidas sobre alergias ou intolerâncias? Consulte nossa equipe antes de pedir.",
                                "Allergy or intolerance question? Please ask a member of staff before ordering."
                            ),
                            fontSize = 12.sp,
                            color = DetailMuted
                        )
                    }

                    // 1-tap Ingredient Removal chips (McDonald's style)
                    if (product.removableIngredients.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = t("Personalizar ingredientes (toque para retirar)", "Customise ingredients (tap to remove)"),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = DetailInk
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                product.removableIngredients.forEach { ingredient ->
                                    val isRemoved = ingredient in removedIngredients
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (isRemoved) DetailRemoveBg else Color.White,
                                        border = BorderStroke(
                                            width = 1.5.dp,
                                            color = if (isRemoved) DetailRemoveInk else DetailBorder
                                        ),
                                        modifier = Modifier.clickable {
                                            removedIngredients = if (isRemoved) {
                                                removedIngredients - ingredient
                                            } else {
                                                removedIngredients + ingredient
                                            }
                                        }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isRemoved) Icons.Default.Close else Icons.Default.Check,
                                                contentDescription = null,
                                                tint = if (isRemoved) DetailRemoveInk else Color(0xFF15803D),
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = if (isRemoved) {
                                                    t("Sem $ingredient", "No $ingredient")
                                                } else {
                                                    ingredient
                                                },
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isRemoved) DetailRemoveInk else DetailInk,
                                                textDecoration = if (isRemoved) TextDecoration.LineThrough else TextDecoration.None
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Variations & Extras
                    availableVariations.forEach { variation ->
                        val isSingle = variation.type != "check"
                        val selectedIds = selections[variation.id].orEmpty()
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = DetailSurfaceSoft,
                            border = BorderStroke(1.dp, DetailBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = variation.name,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = DetailInk,
                                        fontSize = 14.sp
                                    )
                                    if (variation.required) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (selectedIds.isEmpty()) Color(0xFFFEE2E2) else Color(0xFFDCFCE7)
                                        ) {
                                            Text(
                                                text = if (selectedIds.isEmpty()) t("Obrigatório", "Required") else t("OK", "Done"),
                                                color = if (selectedIds.isEmpty()) DetailRemoveInk else Color(0xFF166534),
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }

                                variation.options.filter { it.available }.forEach { opt ->
                                    val checked = opt.id in selectedIds
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (checked) brandAccent.copy(alpha = 0.08f) else Color.White)
                                            .clickable {
                                                selections[variation.id] = if (isSingle) {
                                                    setOf(opt.id)
                                                } else {
                                                    if (checked) selectedIds - opt.id else selectedIds + opt.id
                                                }
                                            }
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (isSingle) {
                                            RadioButton(
                                                selected = checked,
                                                onClick = null,
                                                colors = RadioButtonDefaults.colors(selectedColor = brandAccent)
                                            )
                                        } else {
                                            Checkbox(
                                                checked = checked,
                                                onCheckedChange = null,
                                                colors = CheckboxDefaults.colors(checkedColor = brandAccent)
                                            )
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = opt.name,
                                            color = DetailInk,
                                            fontSize = 14.sp,
                                            fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (opt.additionalPrice > 0.0) {
                                            Text(
                                                text = "+${AppLocaleManager.formatCurrency(opt.additionalPrice, appLocale)}",
                                                color = brandAccent,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Optional notes
                    OutlinedTextField(
                        value = freeNote,
                        onValueChange = { freeNote = it.take(160) },
                        label = { Text(t("Observação opcional", "Special instructions (optional)")) },
                        placeholder = { Text(t("Ex.: bem passado, molho à parte...", "e.g. well done, sauce on the side...")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = DetailInk,
                            unfocusedTextColor = DetailInk,
                            focusedBorderColor = brandAccent,
                            unfocusedBorderColor = DetailBorder,
                            focusedLabelColor = brandAccent,
                            unfocusedLabelColor = DetailMuted
                        )
                    )
                }

                // Sticky bottom bar: Quantity stepper + Add to Basket CTA
                HorizontalDivider(color = DetailBorder, thickness = 1.dp)
                Surface(color = Color.White, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = DetailSurfaceSoft,
                            border = BorderStroke(1.dp, DetailBorder)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                IconButton(
                                    onClick = { if (quantity > 1) quantity -= 1 },
                                    enabled = quantity > 1
                                ) {
                                    Icon(
                                        Icons.Default.Remove,
                                        contentDescription = t("Diminuir", "Decrease"),
                                        tint = if (quantity > 1) DetailInk else Color(0xFFCBD5E1)
                                    )
                                }
                                Text(
                                    text = "$quantity",
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Black,
                                    color = DetailInk,
                                    modifier = Modifier.padding(horizontal = 10.dp)
                                )
                                IconButton(
                                    onClick = { if (quantity < 20) quantity += 1 },
                                    enabled = quantity < 20
                                ) {
                                    Icon(
                                        Icons.Default.Add,
                                        contentDescription = t("Aumentar", "Increase"),
                                        tint = DetailInk
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = {
                                val combinedNotes = buildKioskItemNotes(
                                    removedIngredients = product.removableIngredients.filter { it in removedIngredients },
                                    freeNote = freeNote,
                                    isEnglish = isEnglish
                                )
                                onConfirm(quantity, combinedNotes, selectedList)
                            },
                            enabled = missingRequired == null,
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ctaColor,
                                disabledContainerColor = Color(0xFFCBD5E1)
                            ),
                            contentPadding = PaddingValues(horizontal = 16.dp)
                        ) {
                            Icon(
                                Icons.Default.ShoppingCart,
                                contentDescription = null,
                                tint = onCtaColor,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (missingRequired != null) {
                                    t("Escolha: ${missingRequired.name}", "Select: ${missingRequired.name}")
                                } else {
                                    t(
                                        "Adicionar ao Pedido • ${formatMoney(grandTotal)}",
                                        "Add to Basket • ${formatMoney(grandTotal)}"
                                    )
                                },
                                color = onCtaColor,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

