package com.menupro.mesadigital.ui.manager

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.menupro.mesadigital.network.ExpedienteAtualApi
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.t
import java.text.NumberFormat

@Composable
fun CloseDayDialog(
    expediente: ExpedienteAtualApi?,
    isLoading: Boolean,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onConfirmClose: (observacao: String?, confirmarComPendencias: Boolean) -> Unit
) {
    var observacao by remember { mutableStateOf("") }
    var confirmWithPending by remember { mutableStateOf(false) }

    val hasPending = (expediente?.contasEmAbertoCount ?: 0) > 0 || (expediente?.mesasOcupadas ?: 0) > 0
    val canConfirm = !isLoading && (!hasPending || confirmWithPending)

    AlertDialog(
        onDismissRequest = { if (!isLoading) onDismiss() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.EventAvailable, contentDescription = null, tint = Color(0xFFFF6B35))
                Spacer(Modifier.width(8.dp))
                Text(t("Fechamento do Dia", "End of Day Close"), fontWeight = FontWeight.Bold, color = Color.White)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (expediente == null) {
                    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color(0xFFFF6B35))
                    }
                } else {
                    Text(
                        t("Expediente iniciado em: ${expediente.inicioExpediente}", "Shift started: ${expediente.inicioExpediente}"),
                        fontSize = 12.sp,
                        color = Color.Gray
                    )

                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CloseDayRow(t("Pedidos hoje", "Orders today"), expediente.totalPedidosHoje.toString(), Color.White)
                            CloseDayRow(t("Faturamento hoje", "Revenue today"), currencyFormat.format(expediente.faturamentoHoje), Color(0xFF4CAF50))
                            CloseDayRow(t("Gorjetas hoje", "Tips today"), currencyFormat.format(expediente.gorjetasHoje), Color(0xFF81C784))
                            CloseDayRow(
                                t("Mesas ocupadas", "Occupied tables"),
                                "${expediente.mesasOcupadas}/${expediente.totalMesasAtivas}",
                                if (expediente.mesasOcupadas > 0) Color(0xFFFFB74D) else Color.White
                            )
                        }
                    }

                    if (expediente.faturamentoPorForma.isNotEmpty()) {
                        Text(t("Por forma de pagamento", "By payment method"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.LightGray)
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.06f)),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                expediente.faturamentoPorForma.forEach { (forma, valor) ->
                                    CloseDayRow(formatFormaLabel(forma), currencyFormat.format(valor), Color.White)
                                }
                            }
                        }
                    }

                    if (hasPending) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFF44336).copy(alpha = 0.16f)),
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF44336))
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFFF5252), modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(t("Pendências em aberto!", "Open items remaining!"), color = Color(0xFFFF5252), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                                if (expediente.contasEmAbertoCount > 0) {
                                    Text(
                                        t(
                                            "• ${expediente.contasEmAbertoCount} conta(s) em aberto (${currencyFormat.format(expediente.contasEmAbertoValor)})",
                                            "• ${expediente.contasEmAbertoCount} open bill(s) (${currencyFormat.format(expediente.contasEmAbertoValor)})"
                                        ),
                                        color = Color.White,
                                        fontSize = 12.sp
                                    )
                                }
                                if (expediente.evasoesPendentesCount > 0) {
                                    Text(
                                        t(
                                            "• ${expediente.evasoesPendentesCount} conta(s) sem pagamento (${currencyFormat.format(expediente.evasoesPendentesValor)})",
                                            "• ${expediente.evasoesPendentesCount} unpaid bill(s) (${currencyFormat.format(expediente.evasoesPendentesValor)})"
                                        ),
                                        color = Color(0xFFFF8A80),
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp
                                    )
                                }
                                if (expediente.mesasOcupadas > 0) {
                                    Text(
                                        t(
                                            "• ${expediente.mesasOcupadas} mesa(s) ainda ocupada(s)",
                                            "• ${expediente.mesasOcupadas} table(s) still occupied"
                                        ),
                                        color = Color.White,
                                        fontSize = 12.sp
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(top = 4.dp)
                                ) {
                                    Checkbox(
                                        checked = confirmWithPending,
                                        onCheckedChange = { confirmWithPending = it },
                                        colors = CheckboxDefaults.colors(checkedColor = Color(0xFFF44336))
                                    )
                                    Text(
                                        t(
                                            "Estou ciente e quero encerrar o dia (as pendências continuarão no Caixa).",
                                            "I understand and want to close the day (open bills will stay in the Till)."
                                        ),
                                        color = Color.White,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = observacao,
                        onValueChange = { observacao = it },
                        label = { Text(t("Observação do fechamento (opcional)", "Closing notes (optional)")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (expediente.historico.isNotEmpty()) {
                        HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                        Text(t("Últimos fechamentos", "Recent closings"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.LightGray)
                        expediente.historico.take(5).forEach { h ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(h.dataReferencia, fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Medium)
                                    Text(t("${h.totalPedidos} pedidos • ${h.encerradoEm ?: ""}", "${h.totalPedidos} orders • ${h.encerradoEm ?: ""}"), fontSize = 10.sp, color = Color.Gray)
                                }
                                Text(
                                    currencyFormat.format(h.faturamentoTotal),
                                    fontSize = 12.sp,
                                    color = Color(0xFF4CAF50),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmClose(observacao.trim().ifBlank { null }, confirmWithPending) },
                enabled = canConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Text(t("Encerrar Dia", "Close Day"), color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isLoading) {
                Text(t("Cancelar", "Cancel"), color = Color.Gray)
            }
        }
    )
}

@Composable
private fun CloseDayRow(label: String, value: String, valueColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 13.sp, color = Color.LightGray)
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = valueColor)
    }
}

private fun formatFormaLabel(forma: String): String = when (forma) {
    "pix", "pix_online" -> "PIX"
    "cartao_credito", "credito" -> AppLocaleManager.t("Cartão Crédito", "Credit Card")
    "cartao_debito", "debito" -> AppLocaleManager.t("Cartão Débito", "Debit Card")
    "dinheiro" -> AppLocaleManager.t("Dinheiro", "Cash")
    "voucher" -> "Voucher"
    else -> forma
}

