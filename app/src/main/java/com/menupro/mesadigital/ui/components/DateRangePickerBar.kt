package com.menupro.mesadigital.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.t
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class ReportPeriodOption(
    val code: String,
    val label: String
)

private val ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE
private val DISPLAY_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy")

fun formatIsoDateShort(isoDate: String?): String {
    val clean = isoDate?.trim()?.takeIf { it.isNotBlank() } ?: return "--/--/----"
    return runCatching { LocalDate.parse(clean, ISO_FMT).format(DISPLAY_FMT) }.getOrDefault(clean)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeriodFilterWithCustomRangeBar(
    selectedPeriod: String,
    customStartIso: String?,
    customEndIso: String?,
    includeAllTime: Boolean = true,
    onSelectPreset: (String) -> Unit,
    onApplyCustomRange: (startIso: String, endIso: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showCustomBar by remember(selectedPeriod) { mutableStateOf(selectedPeriod == "custom") }
    var draftStart by remember(customStartIso) {
        mutableStateOf(customStartIso ?: LocalDate.now().minusDays(6).format(ISO_FMT))
    }
    var draftEnd by remember(customEndIso) {
        mutableStateOf(customEndIso ?: LocalDate.now().format(ISO_FMT))
    }
    var localError by remember { mutableStateOf<String?>(null) }
    var pickingStart by remember { mutableStateOf(false) }
    var pickingEnd by remember { mutableStateOf(false) }

    val presets = buildList {
        add(ReportPeriodOption("hoje", t("Hoje", "Today")))
        add(ReportPeriodOption("7d", t("7 dias", "7 days")))
        add(ReportPeriodOption("30d", t("30 dias", "30 days")))
        add(ReportPeriodOption("mes_atual", t("Mês Atual", "This Month")))
        add(ReportPeriodOption("mes_anterior", t("Mês Anterior", "Last Month")))
        if (includeAllTime) {
            add(ReportPeriodOption("todos", t("Tudo", "All Time")))
        }
    }

    val customChipLabel = if (selectedPeriod == "custom" && !customStartIso.isNullOrBlank() && !customEndIso.isNullOrBlank()) {
        "${formatIsoDateShort(customStartIso)} → ${formatIsoDateShort(customEndIso)}"
    } else {
        t("Data X → Data Y", "Date X → Date Y")
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            presets.forEach { opt ->
                val isSelected = selectedPeriod == opt.code && !showCustomBar
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        showCustomBar = false
                        localError = null
                        onSelectPreset(opt.code)
                    },
                    label = {
                        Text(
                            text = opt.label,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) Color.White else Color.LightGray
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ChartPalette.Orange,
                        containerColor = ChartPalette.SurfaceDark
                    )
                )
            }

            FilterChip(
                selected = selectedPeriod == "custom" || showCustomBar,
                onClick = { showCustomBar = !showCustomBar },
                leadingIcon = {
                    Icon(
                        Icons.Default.DateRange,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (selectedPeriod == "custom" || showCustomBar) Color.White else ChartPalette.Cyan
                    )
                },
                label = {
                    Text(
                        text = customChipLabel,
                        fontWeight = if (selectedPeriod == "custom" || showCustomBar) FontWeight.Bold else FontWeight.Medium,
                        color = Color.White
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = ChartPalette.Cyan.copy(alpha = 0.25f),
                    containerColor = ChartPalette.SurfaceDark
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selectedPeriod == "custom" || showCustomBar,
                    borderColor = ChartPalette.BorderSubtle,
                    selectedBorderColor = ChartPalette.Cyan
                )
            )
        }

        if (showCustomBar) {
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ChartPalette.SurfaceDark,
                border = BorderStroke(1.dp, ChartPalette.Cyan.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { pickingStart = true },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ChartPalette.BorderSubtle),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Default.CalendarMonth, contentDescription = null, tint = ChartPalette.Cyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Column(horizontalAlignment = Alignment.Start) {
                                Text(t("De (Data X)", "From (Date X)"), fontSize = 10.sp, color = Color(0xFF9CA3AF))
                                Text(formatIsoDateShort(draftStart), fontSize = 13.sp, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }

                        OutlinedButton(
                            onClick = { pickingEnd = true },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ChartPalette.BorderSubtle),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Default.CalendarMonth, contentDescription = null, tint = ChartPalette.Orange, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Column(horizontalAlignment = Alignment.Start) {
                                Text(t("Até (Data Y)", "To (Date Y)"), fontSize = 10.sp, color = Color(0xFF9CA3AF))
                                Text(formatIsoDateShort(draftEnd), fontSize = 13.sp, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }

                        Button(
                            onClick = {
                                val s = runCatching { LocalDate.parse(draftStart, ISO_FMT) }.getOrNull()
                                val e = runCatching { LocalDate.parse(draftEnd, ISO_FMT) }.getOrNull()
                                if (s == null || e == null) {
                                    localError = AppLocaleManager.t("Selecione datas válidas.", "Select valid dates.")
                                } else if (s.isAfter(e)) {
                                    localError = AppLocaleManager.t("Data inicial não pode ser após a final.", "Start date cannot be after end date.")
                                } else {
                                    localError = null
                                    onApplyCustomRange(draftStart, draftEnd)
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ChartPalette.Orange),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(t("Aplicar", "Apply"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }

                    localError?.let { msg ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = msg,
                            color = ChartPalette.Coral,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ChartPalette.Coral.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }
    }

    if (pickingStart) {
        SingleDatePickerModal(
            initialIso = draftStart,
            title = t("Selecionar Data Inicial", "Select Start Date"),
            onConfirmIso = { iso ->
                draftStart = iso
                localError = null
                pickingStart = false
            },
            onDismiss = { pickingStart = false }
        )
    }

    if (pickingEnd) {
        SingleDatePickerModal(
            initialIso = draftEnd,
            title = t("Selecionar Data Final", "Select End Date"),
            onConfirmIso = { iso ->
                draftEnd = iso
                localError = null
                pickingEnd = false
            },
            onDismiss = { pickingEnd = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SingleDatePickerModal(
    initialIso: String,
    title: String,
    onConfirmIso: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val initialMillis = remember(initialIso) {
        runCatching {
            LocalDate.parse(initialIso, ISO_FMT)
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli()
        }.getOrNull() ?: System.currentTimeMillis()
    }
    val state = rememberDatePickerState(initialSelectedDateMillis = initialMillis)

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = state.selectedDateMillis ?: initialMillis
                    val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                    onConfirmIso(picked.format(ISO_FMT))
                }
            ) {
                Text(t("Confirmar", "Confirm"), color = ChartPalette.Orange, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(t("Cancelar", "Cancel"), color = Color.LightGray)
            }
        },
        colors = DatePickerDefaults.colors(containerColor = Color(0xFF1F232D))
    ) {
        DatePicker(
            state = state,
            title = {
                Text(
                    text = title,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 24.dp, top = 16.dp)
                )
            },
            colors = DatePickerDefaults.colors(
                containerColor = Color(0xFF1F232D),
                titleContentColor = Color.White,
                headlineContentColor = ChartPalette.Amber,
                weekdayContentColor = Color(0xFF9CA3AF),
                subheadContentColor = Color.LightGray,
                dayContentColor = Color.White,
                selectedDayContainerColor = ChartPalette.Orange,
                selectedDayContentColor = Color.White,
                todayContentColor = ChartPalette.Cyan,
                todayDateBorderColor = ChartPalette.Cyan
            )
        )
    }
}

