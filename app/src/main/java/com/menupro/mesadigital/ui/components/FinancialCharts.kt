package com.menupro.mesadigital.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.menupro.mesadigital.ui.i18n.formatMoney
import com.menupro.mesadigital.ui.i18n.t
import kotlin.math.cos
import kotlin.math.sin

object ChartPalette {
    val SurfaceDark = Color(0xFF1A1E26)
    val TrackDark = Color(0xFF282D38)
    val BorderSubtle = Color(0xFF313744)
    val Orange = Color(0xFFFF6B35)
    val Amber = Color(0xFFFFB300)
    val Emerald = Color(0xFF10B981)
    val Mint = Color(0xFF34D399)
    val Cyan = Color(0xFF06B6D4)
    val Sky = Color(0xFF38BDF8)
    val Coral = Color(0xFFEF4444)

    val BarGradients: List<List<Color>> = listOf(
        listOf(Amber, Orange),
        listOf(Sky, Cyan),
        listOf(Mint, Emerald),
        listOf(Orange, Coral)
    )

    val RingColors: List<Color> = listOf(
        Orange,
        Cyan,
        Emerald,
        Amber,
        Sky
    )
}

data class ChartBarPoint(
    val label: String,
    val value: Double,
    val count: Int = 0
)

data class RadialRingSlice(
    val label: String,
    val percent: Double,
    val valueText: String,
    val color: Color
)

/**
 * Vertical rounded capsule bars inside dark pill tracks (zero purple).
 * Tapping any bar selects it and displays the exact revenue & order count.
 */
@Composable
fun CapsuleBarChart(
    points: List<ChartBarPoint>,
    modifier: Modifier = Modifier,
    height: Dp = 148.dp
) {
    if (points.isEmpty()) return
    val visiblePoints = remember(points) {
        if (points.size > 14) points.takeLast(14) else points
    }
    val maxVal = remember(visiblePoints) {
        visiblePoints.maxOfOrNull { it.value }?.takeIf { it > 0.0 } ?: 1.0
    }
    val peakIdx = remember(visiblePoints) {
        visiblePoints.indices.maxByOrNull { visiblePoints[it].value } ?: (visiblePoints.lastIndex)
    }
    var selectedIdx by remember(visiblePoints) { mutableIntStateOf(peakIdx) }
    val safeSelected = selectedIdx.coerceIn(0, visiblePoints.lastIndex)
    val activePoint = visiblePoints[safeSelected]

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${activePoint.label} · ${activePoint.count} ${t("ped.", "ord.")}",
                color = Color(0xFF9CA3AF),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = formatMoney(activePoint.value),
                color = ChartPalette.Amber,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(height),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            visiblePoints.forEachIndexed { idx, pt ->
                val isSelected = idx == safeSelected
                val ratio = (pt.value / maxVal).toFloat().coerceIn(0f, 1f)
                val fillFraction = if (pt.value > 0.0) ratio.coerceAtLeast(0.08f) else 0.02f
                val grad = ChartPalette.BarGradients[idx % ChartPalette.BarGradients.size]

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable { selectedIdx = idx },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .width(if (visiblePoints.size <= 7) 22.dp else 14.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (isSelected) ChartPalette.TrackDark.copy(alpha = 0.95f)
                                else ChartPalette.TrackDark.copy(alpha = 0.65f)
                            ),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(fillFraction)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    Brush.verticalGradient(
                                        colors = if (pt.value > 0.0) grad else listOf(
                                            Color(0xFF3E4554),
                                            Color(0xFF2D323E)
                                        )
                                    )
                                )
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = pt.label,
                        color = if (isSelected) Color.White else Color(0xFF8B93A4),
                        fontSize = 10.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Clip
                    )
                }
            }
        }
    }
}

/**
 * Smooth cubic Bezier area + spline chart for sales trajectory across a date range.
 */
@Composable
fun SmoothSplineAreaChart(
    points: List<ChartBarPoint>,
    modifier: Modifier = Modifier,
    lineColor: Color = ChartPalette.Cyan,
    secondaryColor: Color = ChartPalette.Orange,
    height: Dp = 148.dp
) {
    if (points.isEmpty()) return
    val maxVal = remember(points) { points.maxOfOrNull { it.value }?.takeIf { it > 0.0 } ?: 1.0 }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val padTop = 14.dp.toPx()
                val padBottom = 10.dp.toPx()
                val padX = 8.dp.toPx()
                val drawW = (size.width - padX * 2).coerceAtLeast(1f)
                val drawH = (size.height - padTop - padBottom).coerceAtLeast(1f)

                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                for (step in 0..3) {
                    val y = padTop + drawH * (step / 3f)
                    drawLine(
                        color = Color(0xFF2D3340),
                        start = Offset(padX, y),
                        end = Offset(size.width - padX, y),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = dashEffect
                    )
                }

                val coords = points.mapIndexed { idx, pt ->
                    val x = if (points.size == 1) padX + drawW / 2f
                    else padX + (idx.toFloat() / points.lastIndex.toFloat()) * drawW
                    val norm = (pt.value / maxVal).toFloat().coerceIn(0f, 1f)
                    val y = padTop + drawH * (1f - norm)
                    Offset(x, y)
                }

                if (coords.size >= 2) {
                    val linePath = Path().apply {
                        moveTo(coords.first().x, coords.first().y)
                        for (i in 0 until coords.lastIndex) {
                            val p0 = coords[i]
                            val p1 = coords[i + 1]
                            val cx = (p0.x + p1.x) / 2f
                            cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                        }
                    }

                    val fillPath = Path().apply {
                        addPath(linePath)
                        lineTo(coords.last().x, padTop + drawH)
                        lineTo(coords.first().x, padTop + drawH)
                        close()
                    }

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                lineColor.copy(alpha = 0.38f),
                                secondaryColor.copy(alpha = 0.08f),
                                Color.Transparent
                            ),
                            startY = padTop,
                            endY = padTop + drawH
                        )
                    )

                    drawPath(
                        path = linePath,
                        brush = Brush.horizontalGradient(listOf(secondaryColor, lineColor)),
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                coords.forEachIndexed { idx, center ->
                    val isPeak = points[idx].value >= maxVal && points[idx].value > 0.0
                    drawCircle(
                        color = Color(0xFF151820),
                        radius = if (isPeak) 6.dp.toPx() else 3.5.dp.toPx(),
                        center = center
                    )
                    drawCircle(
                        color = if (isPeak) secondaryColor else lineColor,
                        radius = if (isPeak) 4.dp.toPx() else 2.2.dp.toPx(),
                        center = center
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(points.first().label, color = Color(0xFF8B93A4), fontSize = 11.sp)
            if (points.size > 2) {
                Text(points[points.size / 2].label, color = Color(0xFF8B93A4), fontSize = 11.sp)
            }
            Text(points.last().label, color = Color(0xFF8B93A4), fontSize = 11.sp)
        }
    }
}

/**
 * Concentric circular progress arcs (up to 3 slices) showing payment/channel share cleanly.
 */
@Composable
fun MultiArcGaugeCard(
    centerValue: String,
    centerSubtitle: String,
    slices: List<RadialRingSlice>,
    modifier: Modifier = Modifier
) {
    val shown = remember(slices) { slices.take(3) }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            modifier = Modifier.size(126.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeW = 9.dp.toPx()
                val gap = 4.dp.toPx()
                shown.forEachIndexed { index, slice ->
                    val inset = strokeW / 2f + index * (strokeW + gap)
                    val arcSize = Size(
                        width = (size.width - inset * 2).coerceAtLeast(10f),
                        height = (size.height - inset * 2).coerceAtLeast(10f)
                    )
                    val topLeft = Offset(inset, inset)
                    drawArc(
                        color = ChartPalette.TrackDark,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                    val sweep = (slice.percent.toFloat().coerceIn(0f, 100f) / 100f) * 360f
                    if (sweep > 0f) {
                        drawArc(
                            color = slice.color,
                            startAngle = -90f,
                            sweepAngle = sweep.coerceAtLeast(8f),
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round)
                        )
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = centerValue,
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1
                )
                Text(
                    text = centerSubtitle,
                    color = Color(0xFF9CA3AF),
                    fontSize = 10.sp,
                    maxLines = 1
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            shown.forEach { slice ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(slice.color)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = slice.label,
                            color = Color(0xFFE5E7EB),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "${slice.valueText} (${slice.percent.toInt()}%)",
                        color = slice.color,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

/**
 * 12-dot circular health gauge (inspired by reference radial dots) for key % metrics.
 */
@Composable
fun DottedRadialGauge(
    percent: Int,
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val clamped = percent.coerceIn(0, 100)
    val litDots = ((clamped / 100.0) * 12).toInt().coerceIn(if (clamped > 0) 1 else 0, 12)

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(82.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = (size.minDimension / 2f) - 8.dp.toPx()
                val center = Offset(size.width / 2f, size.height / 2f)
                for (i in 0 until 12) {
                    val angleRad = Math.toRadians((-90.0 + i * 30.0))
                    val x = center.x + (radius * cos(angleRad)).toFloat()
                    val y = center.y + (radius * sin(angleRad)).toFloat()
                    val active = i < litDots
                    drawCircle(
                        color = if (active) accentColor else ChartPalette.TrackDark,
                        radius = if (active) 4.2.dp.toPx() else 3.2.dp.toPx(),
                        center = Offset(x, y)
                    )
                }
            }
            Text(
                text = "$clamped%",
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.sp
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            color = Color(0xFFB8C0CE),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Numbered horizontal pill bar with soft dual-tone gradient on dark track.
 */
@Composable
fun GradientProgressBarRow(
    index: Int,
    label: String,
    countText: String,
    valueText: String,
    percent: Double,
    gradientColors: List<Color>,
    modifier: Modifier = Modifier
) {
    val fraction = (percent / 100.0).toFloat().coerceIn(0f, 1f)
    val badgeNum = String.format("%02d", index + 1)

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Text(
                    text = badgeNum,
                    color = gradientColors.firstOrNull() ?: ChartPalette.Orange,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "$label · $countText",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "$valueText (${String.format("%.1f", percent)}%)",
                color = Color(0xFFE5E7EB),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(50))
                .background(ChartPalette.TrackDark)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(if (percent > 0.0) fraction.coerceAtLeast(0.03f) else 0f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .background(Brush.horizontalGradient(gradientColors))
            )
        }
    }
}

@Composable
fun DeltaBadgePill(
    deltaPct: Double?,
    suffix: String = "",
    modifier: Modifier = Modifier
) {
    if (deltaPct == null) return
    val isPositive = deltaPct >= 0.0
    val color = if (isPositive) ChartPalette.Emerald else ChartPalette.Coral
    val arrow = if (isPositive) "▲" else "▼"
    val formatted = "${if (isPositive) "+" else ""}${String.format("%.1f", deltaPct)}%"
    val fullText = if (suffix.isNotBlank()) "$arrow $formatted $suffix" else "$arrow $formatted"

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
    ) {
        Text(
            text = fullText,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

