package com.menupro.mesadigital.ui.mesa

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.menupro.mesadigital.data.model.Product
import com.menupro.mesadigital.data.model.SelectedVariation
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.t

@Composable
fun ProductCustomizationDialog(
    product: Product,
    onDismiss: () -> Unit,
    onConfirm: (quantity: Int, notes: String?, selectedVariations: List<SelectedVariation>) -> Unit
) {
    var quantity by remember { mutableIntStateOf(1) }
    var notes by remember { mutableStateOf("") }

    // Map variationId -> set of selected optionIds
    val selections = remember { mutableStateMapOf<String, Set<String>>() }

    val availableVariations = product.variations.filter { v -> v.options.any { it.available } }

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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(product.name, fontWeight = FontWeight.Bold, color = Color.White)
                Text(
                    "Base: ${formatMoney(product.price)}",
                    fontSize = 13.sp,
                    color = Color(0xFFFF6B35)
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (product.description.isNotBlank()) {
                    Text(
                        text = product.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.75f)
                    )
                }

                availableVariations.forEach { variation ->
                    val isSingle = variation.type != "check"
                    val selectedIds = selections[variation.id].orEmpty()

                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.06f)),
                        shape = RoundedCornerShape(10.dp)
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
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    fontSize = 14.sp
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (variation.required) {
                                        Color(0xFFE91E63).copy(alpha = 0.2f)
                                    } else {
                                        Color.Gray.copy(alpha = 0.2f)
                                    }
                                ) {
                                    Text(
                                        text = if (variation.required) t("Obrigatório", "Required") else t("Opcional", "Optional"),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (variation.required) Color(0xFFFF80AB) else Color.LightGray,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            variation.options.filter { it.available }.forEach { opt ->
                                val isChecked = opt.id in selectedIds
                                val toggle: () -> Unit = {
                                    selections[variation.id] = if (isSingle) {
                                        setOf(opt.id)
                                    } else {
                                        if (isChecked) selectedIds - opt.id else selectedIds + opt.id
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(onClick = toggle)
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isSingle) {
                                        RadioButton(selected = isChecked, onClick = toggle)
                                    } else {
                                        Checkbox(checked = isChecked, onCheckedChange = { toggle() })
                                    }
                                    Text(
                                        text = opt.name,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (opt.additionalPrice > 0) {
                                        Text(
                                            text = "+ ${formatMoney(opt.additionalPrice)}",
                                            color = Color(0xFF4CAF50),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text(t("Observação do item (opcional)", "Item notes (optional)")) },
                    placeholder = { Text(t("Ex: Sem cebola, molho à parte...", "e.g. No onion, sauce on the side...")) },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                // Quantity stepper
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalIconButton(
                        onClick = { if (quantity > 1) quantity-- },
                        enabled = quantity > 1
                    ) {
                        Icon(Icons.Default.Remove, contentDescription = t("Diminuir", "Decrease"))
                    }
                    Text(
                        text = "$quantity",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                    FilledIconButton(
                        onClick = { quantity++ },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = Color(0xFFFF6B35),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Default.Add, contentDescription = t("Aumentar", "Increase"))
                    }
                }

                if (missingRequired != null) {
                    Text(
                        text = t(
                            "Selecione uma opção em '${missingRequired.name}'",
                            "Please select an option for '${missingRequired.name}'"
                        ),
                        color = Color(0xFFFF80AB),
                        fontSize = 12.sp
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(quantity, notes.trim().takeIf { it.isNotBlank() }, selectedList)
                },
                enabled = missingRequired == null,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) {
                Text(
                    t(
                        "Adicionar • ${formatMoney(grandTotal)}",
                        "Add • ${formatMoney(grandTotal)}"
                    ),
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(t("Cancelar", "Cancel"))
            }
        }
    )
}

