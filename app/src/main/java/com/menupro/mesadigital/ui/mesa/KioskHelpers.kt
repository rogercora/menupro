package com.menupro.mesadigital.ui.mesa

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.menupro.mesadigital.data.model.Product
import com.menupro.mesadigital.ui.i18n.isLightKioskColor
import com.menupro.mesadigital.ui.i18n.t
import kotlinx.coroutines.delay

const val KIOSK_FEATURED_TAB_ID = "__featured__"

data class KioskSidebarTab(
    val id: String,
    val label: String,
    val imageUrl: String?,
    val isFeatured: Boolean = false
)

/**
 * Builds the Kiosk left sidebar tabs:
 * - Optional customizable Featured/Specials tab first (only when enabled and at least 1 product is featured).
 * - Followed by real store categories (no hardcoded "All" product dump).
 */
fun resolveKioskSidebarTabs(
    products: List<Product>,
    categories: List<String>,
    showFeaturedTab: Boolean,
    customFeaturedLabel: String,
    isEnglish: Boolean
): List<KioskSidebarTab> {
    val tabs = mutableListOf<KioskSidebarTab>()
    val featuredProducts = products.filter { it.featured }
    if (showFeaturedTab && featuredProducts.isNotEmpty()) {
        val label = customFeaturedLabel.trim().ifBlank {
            if (isEnglish) "Specials" else "Destaques"
        }
        tabs.add(
            KioskSidebarTab(
                id = KIOSK_FEATURED_TAB_ID,
                label = label,
                imageUrl = featuredProducts.firstOrNull { !it.imageUrl.isNullOrBlank() }?.imageUrl,
                isFeatured = true
            )
        )
    }

    val categoryThumbs = products.groupBy { it.category }
        .mapValues { (_, list) -> list.firstOrNull { !it.imageUrl.isNullOrBlank() }?.imageUrl }
    categories.distinct().forEach { cat ->
        tabs.add(
            KioskSidebarTab(
                id = cat,
                label = cat,
                imageUrl = categoryThumbs[cat],
                isFeatured = false
            )
        )
    }
    return tabs
}

fun buildKioskItemNotes(
    removedIngredients: List<String>,
    freeNote: String,
    isEnglish: Boolean
): String? {
    val parts = mutableListOf<String>()
    val cleanRemoved = removedIngredients.map { it.trim() }.filter { it.isNotBlank() }.distinct()
    if (cleanRemoved.isNotEmpty()) {
        val prefix = if (isEnglish) "No " else "Sem "
        parts.add(cleanRemoved.joinToString(", ") { "$prefix$it" })
    }
    val cleanNote = freeNote.trim()
    if (cleanNote.isNotBlank()) {
        parts.add(cleanNote)
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" • ")
}

/**
 * Resolves attract-screen slide URLs:
 * 1) Store-configured slides take priority.
 * 2) If empty, falls back to distinct product photo URLs so the kiosk always looks ready.
 */
fun resolveAttractSlides(
    configuredSlides: List<String>,
    productImageUrls: List<String>,
    maxSlides: Int = 5
): List<String> {
    val cleanConfigured = configuredSlides
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinct()
        .take(maxSlides)
    if (cleanConfigured.isNotEmpty()) return cleanConfigured

    return productImageUrls
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinct()
        .take(maxSlides)
}

fun resolveKioskHeadline(custom: String, isEnglish: Boolean): String {
    val clean = custom.trim()
    if (clean.isNotBlank()) return clean
    return if (isEnglish) "ORDER & PAY HERE" else "PEÇA E PAGUE AQUI"
}

fun resolveKioskSubtitle(custom: String, isEnglish: Boolean): String {
    val clean = custom.trim()
    if (clean.isNotBlank()) return clean
    return if (isEnglish) "Fast, Fresh & Easy" else "Rápido, fácil e sem fila"
}

/**
 * Monitors user touch activity without intercepting clicks or scrolling.
 * After [timeoutSeconds] of inactivity, shows a [warningSeconds] countdown dialog
 * before invoking [onTimeoutReset] (clear cart + return to Attract Screen).
 */
@Composable
fun KioskInactivityGuard(
    enabled: Boolean,
    timeoutSeconds: Int,
    warningSeconds: Int = 10,
    ctaColor: Color,
    onTimeoutReset: () -> Unit,
    content: @Composable () -> Unit
) {
    var interactionTick by remember { mutableIntStateOf(0) }
    var showWarning by remember { mutableStateOf(false) }
    var remainingSeconds by remember { mutableIntStateOf(warningSeconds) }

    val safeTimeout = timeoutSeconds.coerceIn(30, 180)
    val safeWarning = warningSeconds.coerceIn(5, 30)

    LaunchedEffect(enabled, safeTimeout, interactionTick) {
        if (!enabled) {
            showWarning = false
            return@LaunchedEffect
        }
        showWarning = false
        delay(safeTimeout * 1000L)
        remainingSeconds = safeWarning
        showWarning = true
        while (remainingSeconds > 0) {
            delay(1000L)
            remainingSeconds -= 1
        }
        showWarning = false
        onTimeoutReset()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.any { it.pressed }) {
                            interactionTick += 1
                        }
                    }
                }
            }
    ) {
        content()

        if (showWarning && enabled) {
            Dialog(
                onDismissRequest = { interactionTick += 1 },
                properties = DialogProperties(dismissOnClickOutside = true, dismissOnBackPress = false)
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color.White,
                    shadowElevation = 16.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.TouchApp,
                            contentDescription = null,
                            tint = ctaColor,
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = t("Ainda está aí?", "Still there?"),
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF18181B),
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = t(
                                "Seu pedido será reiniciado em ${remainingSeconds}s.",
                                "Your order will reset in ${remainingSeconds}s."
                            ),
                            fontSize = 15.sp,
                            color = Color(0xFF64748B),
                            textAlign = TextAlign.Center
                        )
                        LinearProgressIndicator(
                            progress = { (remainingSeconds.toFloat() / safeWarning.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = ctaColor,
                            trackColor = Color(0xFFE2E8F0)
                        )
                        Button(
                            onClick = { interactionTick += 1 },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ctaColor)
                        ) {
                            val onCta = if (isLightKioskColor(ctaColor.toArgb().toLong() and 0xFFFFFFFFL)) {
                                Color(0xFF18181B)
                            } else {
                                Color.White
                            }
                            Text(
                                text = t("Sim, continuar pedindo", "Yes, keep ordering"),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = onCta
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                showWarning = false
                                onTimeoutReset()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                text = t("Recomeçar", "Start over"),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF475569)
                            )
                        }
                    }
                }
            }
        }
    }
}

