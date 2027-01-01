package com.menupro.mesadigital.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Paid
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.menupro.mesadigital.network.AdminFinancialDashboardApi
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.t
import kotlin.math.roundToInt

/**
 * Executive financial panel shown at the top of Admin (and Manager when the `relatorios` module is enabled).
 * Uses zero-purple dark chart components inspired by modern telemetry dashboards.
 */
@Composable
fun ExecutiveFinancialPanel(
    dashboard: AdminFinancialDashboardApi,
    showHospitalityContext: Boolean,
    showPurchasingCostContext: Boolean,
    onOpenReports: () -> Unit,
    onOpenHospitality: (() -> Unit)? = null,
    onOpenPurchasing: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val appLocale = LocalAppLocale.current
    val r = dashboard.resumoHoje

    val totalPedidos = r.totalPedidos.coerceAtLeast(0)
    val paidPct = if (totalPedidos > 0) ((r.pedidosPagos.toDouble() / totalPedidos) * 100.0).roundToInt() else 0

    val cardAmount = dashboard.porFormaPagamentoHoje
        .filter { it.codigo.lowercase() in setOf("credito", "debito", "pix", "online", "chip_pin") }
        .sumOf { it.valor }
    val totalReceived = r.totalRecebido
    val digitalPct = if (totalReceived > 0.0) ((cardAmount / totalReceived) * 100.0).roundToInt() else 0

    val deliveryOrders = dashboard.porCanalHoje
        .firstOrNull { it.codigo.equals("delivery", ignoreCase = true) }?.quantidade ?: 0
    val deliveryPct = if (totalPedidos > 0) ((deliveryOrders.toDouble() / totalPedidos) * 100.0).roundToInt() else 0

    val ringSlices = remember(dashboard.porFormaPagamentoHoje, appLocale) {
        dashboard.porFormaPagamentoHoje
            .take(3)
            .mapIndexed { idx, row ->
                RadialRingSlice(
                    label = AppLocaleManager.paymentMethodLabel(row.codigo, appLocale.isEnglish),
                    percent = row.percentual,
                    valueText = AppLocaleManager.formatCurrency(row.valor, appLocale),
                    color = ChartPalette.RingColors[idx % ChartPalette.RingColors.size]
                )
            }
    }

    val chartPoints7d = remember(dashboard.ultimos7Dias) {
        dashboard.ultimos7Dias.map { d ->
            ChartBarPoint(label = d.data, value = d.faturamento, count = d.pedidos)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Hero Card + Health Gauges
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = ChartPalette.SurfaceDark),
            border = BorderStroke(1.dp, ChartPalette.Orange.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                val wide = maxWidth >= 640.dp
                if (wide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HeroTodayRevenueBlock(
                            dashboard = dashboard,
                            onOpenReports = onOpenReports,
                            modifier = Modifier.weight(1.3f)
                        )
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            DottedRadialGauge(
                                percent = paidPct,
                                label = t("Pagos hoje", "Paid today"),
                                accentColor = ChartPalette.Emerald
                            )
                            DottedRadialGauge(
                                percent = digitalPct,
                                label = t("Cartão / Pix", "Card / Digital"),
                                accentColor = ChartPalette.Cyan
                            )
                            DottedRadialGauge(
                                percent = deliveryPct,
                                label = "Delivery",
                                accentColor = ChartPalette.Amber
                            )
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        HeroTodayRevenueBlock(
                            dashboard = dashboard,
                            onOpenReports = onOpenReports,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            DottedRadialGauge(
                                percent = paidPct,
                                label = t("Pagos", "Paid"),
                                accentColor = ChartPalette.Emerald
                            )
                            DottedRadialGauge(
                                percent = digitalPct,
                                label = t("Cartão", "Card"),
                                accentColor = ChartPalette.Cyan
                            )
                            DottedRadialGauge(
                                percent = deliveryPct,
                                label = "Delivery",
                                accentColor = ChartPalette.Amber
                            )
                        }
                    }
                }
            }
        }

        // 2. Charts Pair: 7-Day Capsule Bars + Payment Mix Concentric Rings
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val wide = maxWidth >= 680.dp
            if (wide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Dash7DaysCard(chartPoints7d, Modifier.weight(1.25f))
                    DashPaymentsCard(r.totalRecebido, ringSlices, Modifier.weight(1f))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Dash7DaysCard(chartPoints7d, Modifier.fillMaxWidth())
                    DashPaymentsCard(r.totalRecebido, ringSlices, Modifier.fillMaxWidth())
                }
            }
        }

        // 3. Optional separate B2B Hospitality & Stock Purchasing indicators (non-mixed)
        if ((showHospitalityContext && dashboard.hospitalityMesCount > 0) ||
            (showPurchasingCostContext && dashboard.estoqueEntregasMesCount > 0)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (showHospitalityContext && dashboard.hospitalityMesCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ChartPalette.SurfaceDark,
                        border = BorderStroke(1.dp, ChartPalette.Emerald.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .weight(1f)
                            .then(if (onOpenHospitality != null) Modifier.clickable { onOpenHospitality() } else Modifier)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Default.Celebration, contentDescription = null, tint = ChartPalette.Emerald, modifier = Modifier.size(20.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    t("Hospitality B2B (Mês)", "Hospitality B2B (Month)"),
                                    color = Color(0xFF9CA3AF),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${formatMoney(dashboard.hospitalityMesValor)} · ${dashboard.hospitalityMesCount} ev.",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (showPurchasingCostContext && dashboard.estoqueEntregasMesCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ChartPalette.SurfaceDark,
                        border = BorderStroke(1.dp, ChartPalette.Amber.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .weight(1f)
                            .then(if (onOpenPurchasing != null) Modifier.clickable { onOpenPurchasing() } else Modifier)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Default.LocalShipping, contentDescription = null, tint = ChartPalette.Amber, modifier = Modifier.size(20.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    t("Entregas Estoque (Mês)", "Stock Deliveries (Month)"),
                                    color = Color(0xFF9CA3AF),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${formatMoney(dashboard.estoqueComprasMesValor)} · ${dashboard.estoqueEntregasMesCount}x",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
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
}

@Composable
private fun HeroTodayRevenueBlock(
    dashboard: AdminFinancialDashboardApi,
    onOpenReports: () -> Unit,
    modifier: Modifier = Modifier
) {
    val r = dashboard.resumoHoje
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Default.Paid, contentDescription = null, tint = ChartPalette.Orange, modifier = Modifier.size(20.dp))
            Text(
                text = t("ENTRADAS DE HOJE", "TODAY'S REVENUE"),
                color = Color(0xFF9CA3AF),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
            DeltaBadgePill(
                deltaPct = dashboard.deltaFaturamentoPct,
                suffix = t("vs ontem", "vs yesterday")
            )
        }

        Text(
            text = formatMoney(r.faturamentoLiquido),
            color = Color.White,
            fontSize = 30.sp,
            fontWeight = FontWeight.ExtraBold
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = t("Ontem: ${formatMoney(dashboard.faturamentoOntem)}", "Yesterday: ${formatMoney(dashboard.faturamentoOntem)}"),
                color = Color(0xFF9CA3AF),
                fontSize = 12.sp
            )
            Text("•", color = Color(0xFF4B5563), fontSize = 12.sp)
            Text(
                text = t("Ticket: ${formatMoney(r.ticketMedio)}", "Avg ticket: ${formatMoney(r.ticketMedio)}"),
                color = ChartPalette.Amber,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = ChartPalette.TrackDark
            ) {
                Text(
                    text = t(
                        "${r.pedidosPagos} pagos · ${r.pedidosPendentes} abertos · Gorjetas ${formatMoney(r.totalGorjetas)}",
                        "${r.pedidosPagos} paid · ${r.pedidosPendentes} open · Tips ${formatMoney(r.totalGorjetas)}"
                    ),
                    color = Color(0xFFD1D5DB),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onOpenReports,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ChartPalette.Orange)
            ) {
                Icon(Icons.Default.Assessment, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = t("Relatório X→Y", "Date Report"),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun Dash7DaysCard(
    points: List<ChartBarPoint>,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = ChartPalette.SurfaceDark),
        border = BorderStroke(1.dp, ChartPalette.BorderSubtle),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.TrendingUp, contentDescription = null, tint = ChartPalette.Cyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = t("Últimos 7 Dias (Toque na barra)", "Last 7 Days (Tap a bar)"),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
            Spacer(Modifier.height(10.dp))
            if (points.isEmpty()) {
                Text(
                    text = t("Sem vendas registradas nos últimos 7 dias.", "No sales recorded in the last 7 days."),
                    color = Color.Gray,
                    fontSize = 12.sp
                )
            } else {
                CapsuleBarChart(points = points, height = 122.dp)
            }
        }
    }
}

@Composable
private fun DashPaymentsCard(
    totalReceived: Double,
    slices: List<RadialRingSlice>,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = ChartPalette.SurfaceDark),
        border = BorderStroke(1.dp, ChartPalette.BorderSubtle),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AccountBalanceWallet, contentDescription = null, tint = ChartPalette.Emerald, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = t("Formas de Pagamento Hoje", "Payment Split Today"),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
            Spacer(Modifier.height(10.dp))
            if (slices.isEmpty()) {
                Text(
                    text = t("Nenhum pagamento confirmado hoje.", "No confirmed payments today."),
                    color = Color.Gray,
                    fontSize = 12.sp
                )
            } else {
                MultiArcGaugeCard(
                    centerValue = formatMoney(totalReceived),
                    centerSubtitle = t("Recebido", "Received"),
                    slices = slices
                )
            }
        }
    }
}

