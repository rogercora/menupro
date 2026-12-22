package com.menupro.mesadigital.ui.printer

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.menupro.mesadigital.printer.EscPosDocument
import com.menupro.mesadigital.printer.PrinterConfig
import com.menupro.mesadigital.ui.i18n.t

@Composable
fun PrintPreviewDialog(
    document: EscPosDocument,
    config: PrinterConfig,
    isPrinting: Boolean,
    statusMessage: String? = null,
    onPrint: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!isPrinting) onDismiss() },
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Print, contentDescription = null, tint = Color(0xFFFF6B35))
                    Spacer(Modifier.width(8.dp))
                    Text(document.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color(0xFFFF6B35).copy(alpha = 0.2f)
                ) {
                    Text(
                        t("Papel ${config.paperLabel}", "Paper ${config.paperLabel}"),
                        color = Color(0xFFFF6B35),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFFFBF8F1),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(14.dp)
                    ) {
                        Text(
                            text = document.previewText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            color = Color(0xFF1F1F1F)
                        )
                    }
                }

                Text(
                    text = when (config.connectionType) {
                        PrinterConfig.MODE_TCP -> t(
                            "Destino: TCP ${config.tcpHost}:${config.tcpPort}",
                            "Destination: TCP ${config.tcpHost}:${config.tcpPort}"
                        )
                        PrinterConfig.MODE_BLUETOOTH -> t(
                            "Destino: Bluetooth (${config.bluetoothName.ifBlank { config.bluetoothAddress }})",
                            "Destination: Bluetooth (${config.bluetoothName.ifBlank { config.bluetoothAddress }})"
                        )
                        else -> t(
                            "Modo pré-visualização: configure uma impressora em Admin > Impressora para imprimir.",
                            "Preview mode: configure a printer in Admin > Printer to print."
                        )
                    },
                    fontSize = 11.sp,
                    color = Color.LightGray
                )

                statusMessage?.let { msg ->
                    Text(
                        text = msg,
                        fontSize = 12.sp,
                        color = if (msg.startsWith("Falha") || msg.startsWith("Failed")) Color(0xFFFF5252) else Color(0xFF81C784),
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        },
        confirmButton = {
            if (config.connectionType != PrinterConfig.MODE_PREVIEW) {
                Button(
                    onClick = onPrint,
                    enabled = !isPrinting,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
                ) {
                    if (isPrinting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(t("Imprimir Agora", "Print Now"), color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isPrinting) {
                Text(t("Fechar", "Close"), color = if (config.connectionType == PrinterConfig.MODE_PREVIEW) Color(0xFFFF6B35) else Color.Gray, fontWeight = FontWeight.SemiBold)
            }
        }
    )
}

