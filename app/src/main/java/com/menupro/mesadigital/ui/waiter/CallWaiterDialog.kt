package com.menupro.mesadigital.ui.waiter

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.t
import kotlinx.coroutines.delay
import androidx.compose.material.icons.automirrored.filled.HelpOutline

@Composable
fun CallWaiterDialog(
    tableNumber: Int,
    onDismiss: () -> Unit,
    onConfirm: (reason: String) -> Unit
) {
    var selectedReason by remember { mutableStateOf<String?>(null) }
    var isSending by remember { mutableStateOf(false) }
    var isSent by remember { mutableStateOf(false) }
    
    val reasons = listOf(
        Triple("Fazer pedido", "Place an order", Icons.Default.Restaurant),
        Triple("Pedir mais água", "Request more water", Icons.Default.LocalDrink),
        Triple("Solicitar conta", "Request the bill", Icons.Default.CreditCard),
        Triple("Outro", "Other", Icons.AutoMirrored.Filled.HelpOutline)
    )
    
    LaunchedEffect(isSent) {
        if (isSent) {
            delay(2000)
            onDismiss()
        }
    }
    
    Dialog(onDismissRequest = { if (!isSending) onDismiss() }) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            shape = RoundedCornerShape(24.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (isSent) {
                    // Success state
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = t("Garçom chamado!", "Waiter called!"),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = t("Ele virá à sua mesa em instantes", "Someone will be at your table shortly"),
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    // Selection state
                    Icon(
                        imageVector = Icons.Default.NotificationsActive,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = t("Chamar Garçom", "Call Waiter"),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = t("Mesa $tableNumber", "Table $tableNumber"),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    
                    Spacer(Modifier.height(24.dp))
                    Text(
                        text = t("Motivo:", "Reason:"),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    
                    // Reason options
                    reasons.forEach { (ptReason, enReason, icon) ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = if (selectedReason == ptReason) 
                                MaterialTheme.colorScheme.primaryContainer 
                            else 
                                MaterialTheme.colorScheme.surfaceVariant,
                            onClick = { selectedReason = ptReason }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(icon, null, Modifier.size(24.dp))
                                Spacer(Modifier.width(12.dp))
                                Text(t(ptReason, enReason), style = MaterialTheme.typography.bodyLarge)
                                Spacer(Modifier.weight(1f))
                                if (selectedReason == ptReason) {
                                    Icon(
                                        Icons.Default.Check,
                                        null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                    
                    Spacer(Modifier.height(24.dp))
                    
                    // Buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f),
                            enabled = !isSending
                        ) {
                            Text(t("Cancelar", "Cancel"))
                        }
                        
                        Button(
                            onClick = { 
                                if (selectedReason != null) {
                                    isSending = true
                                    val localizedReason = reasons.firstOrNull { it.first == selectedReason }
                                        ?.let { AppLocaleManager.t(it.first, it.second) }
                                        ?: selectedReason!!
                                    onConfirm(localizedReason)
                                    isSent = true
                                    isSending = false
                                }
                            },
                            modifier = Modifier.weight(1f),
                            enabled = selectedReason != null && !isSending
                        ) {
                            if (isSending) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text(t("Chamar", "Call"))
                            }
                        }
                    }
                }
            }
        }
    }
}
