package com.menupro.mesadigital.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.menupro.mesadigital.network.VariacaoApi

@Composable
fun ProductVariationsDialog(
    productName: String,
    variations: List<VariacaoApi>,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onCreateVariation: (nome: String, tipo: String, obrigatorio: Boolean) -> Unit,
    onDeleteVariation: (variationId: String) -> Unit,
    onCreateOption: (variationId: String, nome: String, precoAdicional: Double) -> Unit,
    onDeleteOption: (optionId: String) -> Unit
) {
    var newGroupName by remember { mutableStateOf("") }
    var newGroupType by remember { mutableStateOf("radio") }
    var newGroupRequired by remember { mutableStateOf(false) }

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = Color(0xFFFF6B35),
        unfocusedBorderColor = Color.Gray,
        focusedLabelColor = Color(0xFFFF6B35),
        unfocusedLabelColor = Color.Gray,
        cursorColor = Color(0xFFFF6B35)
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Variações e Adicionais", color = Color.White, fontWeight = FontWeight.Bold)
                Text(productName, color = Color.Gray, fontSize = 13.sp)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Add new group
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.06f)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Novo grupo",
                            color = Color(0xFFFF6B35),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                        OutlinedTextField(
                            value = newGroupName,
                            onValueChange = { newGroupName = it },
                            label = { Text("Ex: Ponto da carne, Adicionais") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            colors = textFieldColors
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = newGroupType == "radio",
                                onClick = { newGroupType = "radio" },
                                label = { Text("Escolha única") }
                            )
                            FilterChip(
                                selected = newGroupType == "check",
                                onClick = { newGroupType = "check" },
                                label = { Text("Múltipla") }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = newGroupRequired,
                                    onCheckedChange = { newGroupRequired = it }
                                )
                                Text("Obrigatório", color = Color.White, fontSize = 13.sp)
                            }
                            Button(
                                onClick = {
                                    if (newGroupName.isNotBlank()) {
                                        onCreateVariation(newGroupName.trim(), newGroupType, newGroupRequired)
                                        newGroupName = ""
                                        newGroupRequired = false
                                    }
                                },
                                enabled = newGroupName.isNotBlank() && !isLoading,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Grupo")
                            }
                        }
                    }
                }

                if (isLoading && variations.isEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color(0xFFFF6B35), modifier = Modifier.size(28.dp))
                    }
                } else if (variations.isEmpty()) {
                    Text(
                        "Nenhuma variação cadastrada ainda.",
                        color = Color.Gray,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }

                // Existing groups
                variations.forEach { variation ->
                    var newOptionName by remember(variation.id) { mutableStateOf("") }
                    var newOptionPrice by remember(variation.id) { mutableStateOf("0") }

                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = variation.nomeVariacao,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                    val meta = buildString {
                                        append(if (variation.tipo == "check") "Múltipla" else "Única")
                                        if (variation.obrigatorio) append(" • Obrigatório")
                                    }
                                    Text(meta, color = Color.Gray, fontSize = 11.sp)
                                }
                                IconButton(
                                    onClick = { onDeleteVariation(variation.id) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Excluir grupo",
                                        tint = Color.Red,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            // Options list
                            variation.opcoes.forEach { opt ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color.Black.copy(alpha = 0.2f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = opt.nomeOpcao,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = if (opt.precoAdicional > 0) "+ R$ %.2f".format(opt.precoAdicional) else "Incluso",
                                        color = if (opt.precoAdicional > 0) Color(0xFF4CAF50) else Color.Gray,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    IconButton(
                                        onClick = { onDeleteOption(opt.id) },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = "Remover opção",
                                            tint = Color.Red.copy(alpha = 0.85f),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }

                            // Add option row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = newOptionName,
                                    onValueChange = { newOptionName = it },
                                    label = { Text("Opção") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1.4f),
                                    colors = textFieldColors
                                )
                                OutlinedTextField(
                                    value = newOptionPrice,
                                    onValueChange = { newOptionPrice = it.filter { c -> c.isDigit() || c == '.' || c == ',' } },
                                    label = { Text("+R$") },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.75f),
                                    colors = textFieldColors
                                )
                                FilledIconButton(
                                    onClick = {
                                        val price = newOptionPrice.replace(',', '.').toDoubleOrNull() ?: 0.0
                                        if (newOptionName.isNotBlank() && price >= 0.0) {
                                            onCreateOption(variation.id, newOptionName.trim(), price)
                                            newOptionName = ""
                                            newOptionPrice = "0"
                                        }
                                    },
                                    enabled = newOptionName.isNotBlank() && !isLoading,
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = Color(0xFF4CAF50),
                                        contentColor = Color.White
                                    )
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = "Adicionar opção")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Fechar", color = Color(0xFFFF6B35), fontWeight = FontWeight.Bold)
            }
        }
    )
}

