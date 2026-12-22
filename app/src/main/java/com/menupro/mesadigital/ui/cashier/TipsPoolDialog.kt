package com.menupro.mesadigital.ui.cashier

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.VolunteerActivism
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.menupro.mesadigital.network.GorjetasOverviewApi
import com.menupro.mesadigital.ui.i18n.t
import java.text.NumberFormat

@Composable
fun TipsPoolDialog(
    overview: GorjetasOverviewApi?,
    isLoading: Boolean,
    canDistribute: Boolean,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onDistribute: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.VolunteerActivism, contentDescription = null, tint = Color(0xFF4CAF50))
                Spacer(Modifier.width(8.dp))
                Text(t("Pool de Gorjetas", "Tips Pool"), fontWeight = FontWeight.Bold, color = Color.White)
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
                when {
                    isLoading && overview == null -> {
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Color(0xFFFF6B35))
                        }
                    }
                    overview == null -> {
                        Text(
                            t(
                                "Não foi possível carregar os dados de gorjetas.",
                                "Could not load tips data."
                            ),
                            color = Color.Gray
                        )
                    }
                    else -> {
                        val hoje = overview.hoje
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = Color(0xFF4CAF50).copy(alpha = 0.14f)
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        t("Hoje (${hoje.dataReferencia})", "Today (${hoje.dataReferencia})"),
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (hoje.distribuido) Color(0xFF4CAF50).copy(alpha = 0.25f)
                                        else Color(0xFFFFA000).copy(alpha = 0.25f)
                                    ) {
                                        Text(
                                            text = if (hoje.distribuido) t("DISTRIBUÍDO", "DISTRIBUTED") else t("PENDENTE", "PENDING"),
                                            color = if (hoje.distribuido) Color(0xFF81C784) else Color(0xFFFFCC80),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    currencyFormat.format(hoje.valorTotalRecebido),
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF4CAF50)
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.People, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        t(
                                            "${overview.garconsAtivos.size} garçom(ns) ativo(s) • ${currencyFormat.format(hoje.valorPorGarcom)} cada",
                                            "${overview.garconsAtivos.size} active waiter(s) • ${currencyFormat.format(hoje.valorPorGarcom)} each"
                                        ),
                                        fontSize = 12.sp,
                                        color = Color.White.copy(alpha = 0.8f)
                                    )
                                }
                            }
                        }

                        if (overview.garconsAtivos.isNotEmpty()) {
                            Text(t("Garçons ativos:", "Active waiters:"), color = Color.White, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                            overview.garconsAtivos.forEach { g ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("• ${g.nome}", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                                    val share = if (overview.garconsAtivos.isNotEmpty()) {
                                        hoje.valorTotalRecebido / overview.garconsAtivos.size
                                    } else 0.0
                                    Text(currencyFormat.format(share), color = Color(0xFF4CAF50), fontSize = 13.sp)
                                }
                            }
                        }

                        if (overview.historico.isNotEmpty()) {
                            HorizontalDivider(color = Color.Gray.copy(alpha = 0.3f))
                            Text(t("Histórico recente:", "Recent history:"), color = Color.White, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                            overview.historico.take(7).forEach { pool ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (pool.distribuido) {
                                            Icon(
                                                Icons.Default.CheckCircle,
                                                contentDescription = null,
                                                tint = Color(0xFF4CAF50),
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                        }
                                        Text(pool.dataReferencia, color = Color.Gray, fontSize = 12.sp)
                                    }
                                    Text(
                                        currencyFormat.format(pool.valorTotalRecebido),
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (canDistribute && overview != null && overview.hoje.valorTotalRecebido > 0 && !overview.hoje.distribuido) {
                Button(
                    onClick = onDistribute,
                    enabled = !isLoading,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
                ) {
                    Text(t("Distribuir Hoje", "Distribute Today"), fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(t("Fechar", "Close"))
            }
        }
    )
}

