package com.menupro.mesadigital.ui.orders

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.menupro.mesadigital.ui.i18n.t

@Composable
fun FeedbackDialog(
    orderNumber: Int?,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (rating: Int, comment: String) -> Unit
) {
    var rating by remember { mutableIntStateOf(5) }
    var comment by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        title = {
            Column {
                Text(t("Como foi sua experiência?", "How was your experience?"), fontWeight = FontWeight.Bold, color = Color.White)
                Text(
                    text = if (orderNumber != null) {
                        t(
                            "Pedido #$orderNumber pago! Sua opinião é muito importante.",
                            "Order #$orderNumber paid! Your feedback means a lot to us."
                        )
                    } else {
                        t(
                            "Pagamento confirmado! Sua opinião é muito importante.",
                            "Payment confirmed! Your feedback means a lot to us."
                        )
                    },
                    fontSize = 13.sp,
                    color = Color.Gray
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    (1..5).forEach { star ->
                        IconButton(
                            onClick = { rating = star },
                            enabled = !isSubmitting
                        ) {
                            Icon(
                                imageVector = if (star <= rating) Icons.Default.Star else Icons.Outlined.StarOutline,
                                contentDescription = t("$star estrelas", "$star stars"),
                                tint = if (star <= rating) Color(0xFFFFD700) else Color.Gray,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }
                }

                Text(
                    text = when (rating) {
                        1 -> t("Muito ruim", "Very poor")
                        2 -> t("Regular", "Fair")
                        3 -> t("Bom", "Good")
                        4 -> t("Muito bom", "Very good")
                        else -> t("Excelente!", "Excellent!")
                    },
                    color = Color(0xFFFFD700),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )

                OutlinedTextField(
                    value = comment,
                    onValueChange = { comment = it },
                    label = { Text(t("Comentário (opcional)", "Comment (optional)")) },
                    placeholder = { Text(t("Conte o que achou da comida e do atendimento...", "Tell us what you thought of the food and service...")) },
                    maxLines = 3,
                    enabled = !isSubmitting,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(rating, comment.trim()) },
                enabled = !isSubmitting,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text(t("Enviar Avaliação", "Submit Review"), fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSubmitting) {
                Text(t("Agora não", "Not now"))
            }
        }
    )
}

