package com.menupro.mesadigital.ui.orders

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
import com.menupro.mesadigital.network.PedidoApi
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.t

@Composable
fun SplitBillDialog(
    tableNumber: Int,
    orders: List<PedidoApi>,
    onDismiss: () -> Unit,
    onRequestBill: () -> Unit
) {
    val totalOpen = orders.sumOf { it.total }
    var tabIndex by remember { mutableIntStateOf(0) }
    var peopleCount by remember { mutableIntStateOf(2) }
    val selectedItemKeys = remember { mutableStateMapOf<String, Boolean>() }

    val flatItems = remember(orders) {
        orders.flatMap { order ->
            order.itens.mapIndexed { idx, item ->
                Triple("${order.id}_$idx", order.numeroPedido, item)
            }
        }
    }
    val selectedSubtotal = flatItems
        .filter { selectedItemKeys[it.first] == true }
        .sumOf { it.third.precoTotal }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(t("Dividir Conta", "Split Bill"), fontWeight = FontWeight.Bold, color = Color.White)
                Text(
                    t(
                        "Mesa $tableNumber • Total em aberto: ${formatMoney(totalOpen)}",
                        "Table $tableNumber • Outstanding total: ${formatMoney(totalOpen)}"
                    ),
                    fontSize = 13.sp,
                    color = Color(0xFFFF6B35)
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = tabIndex == 0,
                        onClick = { tabIndex = 0 },
                        label = { Text(t("Igualmente", "Equally")) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = tabIndex == 1,
                        onClick = { tabIndex = 1 },
                        label = { Text(t("Por Itens", "By Item")) },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (tabIndex == 0) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(t("Quantas pessoas vão dividir?", "How many people are splitting?"), color = Color.White)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FilledTonalIconButton(
                                    onClick = { if (peopleCount > 2) peopleCount-- },
                                    enabled = peopleCount > 2
                                ) {
                                    Icon(Icons.Default.Remove, contentDescription = t("Menos", "Less"))
                                }
                                Text(
                                    text = "$peopleCount",
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 24.dp)
                                )
                                FilledIconButton(
                                    onClick = { if (peopleCount < 12) peopleCount++ },
                                    enabled = peopleCount < 12,
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = Color(0xFFFF6B35),
                                        contentColor = Color.White
                                    )
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = t("Mais", "More"))
                                }
                            }
                            HorizontalDivider(color = Color.Gray.copy(alpha = 0.3f))
                            Text(t("Cada pessoa paga:", "Each person pays:"), color = Color.Gray, fontSize = 12.sp)
                            Text(
                                text = formatMoney(totalOpen / peopleCount),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF4CAF50)
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            t("Marque os itens da sua parte:", "Select the items for your share:"),
                            color = Color.Gray,
                            fontSize = 12.sp
                        )
                        flatItems.forEach { (key, numPedido, item) ->
                            val checked = selectedItemKeys[key] == true
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedItemKeys[key] = !checked }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { selectedItemKeys[key] = it }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${item.quantidade}x ${item.nomeProduto}",
                                        color = Color.White,
                                        fontSize = 13.sp
                                    )
                                    Text(
                                        t("Pedido #$numPedido", "Order #$numPedido"),
                                        color = Color.Gray,
                                        fontSize = 11.sp
                                    )
                                }
                                Text(
                                    formatMoney(item.precoTotal),
                                    color = Color(0xFF4CAF50),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF4CAF50).copy(alpha = 0.15f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(t("Subtotal selecionado:", "Selected subtotal:"), color = Color.White, fontWeight = FontWeight.Medium)
                            Text(
                                formatMoney(selectedSubtotal),
                                color = Color(0xFF4CAF50),
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    onRequestBill()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) {
                Text(t("Pedir Conta", "Request Bill"), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(t("Fechar", "Close"))
            }
        }
    )
}

