package com.menupro.mesadigital.ui.mesa

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contactless
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.geometry.Offset
import coil.compose.AsyncImage
import com.menupro.mesadigital.kiosk.KioskExitDialog
import com.menupro.mesadigital.ui.MainActivity
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.CustomerBrLanguageToggle
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.kioskColor
import com.menupro.mesadigital.ui.i18n.kioskOnColor
import com.menupro.mesadigital.ui.i18n.t
import kotlinx.coroutines.delay

@Composable
fun KioskAttractScreen(
    productImageUrls: List<String>,
    onStart: () -> Unit,
    onKioskExitAuthorized: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val appLocale = LocalAppLocale.current
    val brandAccent = kioskColor(appLocale.totemCorDestaque, "#EA580C")
    val ctaColor = kioskColor(appLocale.totemCorBotaoPrincipal, "#15803D")
    val onCtaColor = kioskOnColor(appLocale.totemCorBotaoPrincipal, "#15803D")

    val slides = remember(appLocale.totemImagensEspera, productImageUrls) {
        resolveAttractSlides(appLocale.totemImagensEspera, productImageUrls)
    }

    var currentIndex by remember(slides) { mutableIntStateOf(0) }
    LaunchedEffect(slides) {
        if (slides.size <= 1) return@LaunchedEffect
        while (true) {
            delay(6000L)
            currentIndex = (currentIndex + 1) % slides.size
        }
    }

    // Discreet 5-tap gesture on store badge for staff Kiosk exit
    var showKioskExitDialog by remember { mutableStateOf(false) }
    var badgeTapCount by remember { mutableIntStateOf(0) }
    var lastBadgeTapTime by remember { mutableLongStateOf(0L) }

    val pulseTransition = rememberInfiniteTransition(label = "ctaPulse")
    val ctaScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.022f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ctaScale"
    )

    if (showKioskExitDialog && onKioskExitAuthorized != null) {
        val mainActivity = context as? MainActivity
        KioskExitDialog(
            tableNumber = 0,
            onValidatePin = { enteredPin ->
                val resp = mainActivity?.apiClient?.validateKioskExit(
                    pin = enteredPin,
                    mesaNumero = null,
                    tabletId = "kiosk-attract"
                )
                (resp?.success == true) to (resp?.error ?: resp?.message)
            },
            onValidateCredentials = { email, senha ->
                val resp = mainActivity?.apiClient?.validateKioskExit(
                    email = email,
                    senha = senha,
                    mesaNumero = null,
                    tabletId = "kiosk-attract"
                )
                (resp?.success == true) to (resp?.error ?: resp?.message)
            },
            onLockoutAlert = { attempts ->
                mainActivity?.apiClient?.createSecurityAlert(
                    mesaNumero = null,
                    tabletId = "kiosk-attract",
                    tipo = "tentativa_sair_app",
                    nivel = "critico",
                    descricao = AppLocaleManager.t(
                        "3 tentativas incorretas de PIN de saída no Quiosque.",
                        "3 incorrect Kiosk exit PIN attempts."
                    ),
                    tentativasAcumuladas = attempts
                )
            },
            onDismiss = { showKioskExitDialog = false },
            onAuthorized = {
                showKioskExitDialog = false
                onKioskExitAuthorized()
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF141414))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onStart
            )
    ) {
        // Animated full-bleed background carousel (Ken Burns subtle zoom)
        if (slides.isNotEmpty()) {
            val activeUrl = slides[currentIndex.coerceIn(0, slides.lastIndex)]
            Crossfade(
                targetState = activeUrl,
                animationSpec = tween(durationMillis = 900),
                label = "attractCrossfade"
            ) { url ->
                val zoom = remember(url) { Animatable(1.0f) }
                LaunchedEffect(url) {
                    zoom.snapTo(1.0f)
                    zoom.animateTo(
                        targetValue = 1.09f,
                        animationSpec = tween(durationMillis = 6500, easing = LinearEasing)
                    )
                }
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = zoom.value
                            scaleY = zoom.value
                        }
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF18181B),
                                brandAccent.copy(alpha = 0.72f),
                                Color(0xFF141414)
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Restaurant,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.14f),
                    modifier = Modifier.size(220.dp)
                )
            }
        }

        // High-contrast scrim for crisp white typography
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.55f),
                        0.32f to Color.Black.copy(alpha = 0.18f),
                        0.68f to Color.Black.copy(alpha = 0.65f),
                        1.0f to Color.Black.copy(alpha = 0.88f)
                    )
                )
        )

        // Top store badge + BR-only language switch
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color.White.copy(alpha = 0.94f),
                shadowElevation = 6.dp,
                modifier = Modifier.clickable(enabled = onKioskExitAuthorized != null) {
                    val now = System.currentTimeMillis()
                    if (now - lastBadgeTapTime > 3000L) badgeTapCount = 0
                    badgeTapCount += 1
                    lastBadgeTapTime = now
                    if (badgeTapCount >= 5) {
                        badgeTapCount = 0
                        showKioskExitDialog = true
                    }
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (appLocale.totemLogoUrl.isNotBlank()) {
                        AsyncImage(
                            model = appLocale.totemLogoUrl,
                            contentDescription = appLocale.nomeEstabelecimento,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(brandAccent)
                        )
                    }
                    Text(
                        text = appLocale.nomeEstabelecimento.uppercase(),
                        color = Color(0xFF18181B),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp
                    )
                }
            }

            CustomerBrLanguageToggle()
        }

        // Slide indicator dots (when multiple slides)
        if (slides.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 86.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                slides.forEachIndexed { idx, _ ->
                    Box(
                        modifier = Modifier
                            .height(6.dp)
                            .width(if (idx == currentIndex) 26.dp else 8.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(
                                if (idx == currentIndex) Color.White else Color.White.copy(alpha = 0.4f)
                            )
                    )
                }
            }
        }

        // Bottom call-to-action area (adapts cleanly to landscape tablets & vertical kiosks)
        BoxWithConstraints(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            val isCompactHeight = maxHeight < 700.dp
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = if (isCompactHeight) 18.dp else 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (isCompactHeight) 10.dp else 16.dp)
            ) {
                Text(
                    text = resolveKioskHeadline(appLocale.totemTituloEspera, appLocale.isEnglish),
                    style = TextStyle(
                        fontSize = if (isCompactHeight) 34.sp else 42.sp,
                        lineHeight = if (isCompactHeight) 38.sp else 46.sp,
                        fontWeight = FontWeight.Black,
                        color = Color.White,
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.65f),
                            offset = Offset(0f, 3f),
                            blurRadius = 10f
                        )
                    ),
                    textAlign = TextAlign.Center
                )

                Text(
                    text = resolveKioskSubtitle(appLocale.totemSubtituloEspera, appLocale.isEnglish),
                    fontSize = if (isCompactHeight) 16.sp else 18.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.92f),
                    textAlign = TextAlign.Center
                )

                // Payment method badges (PIX shown ONLY on Brazil stores)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AttractPayBadge(Icons.Default.Contactless, "Contactless")
                    AttractPayBadge(Icons.Default.CreditCard, t("Cartão", "Card"))
                    AttractPayBadge(Icons.Default.Smartphone, "Tap & Pay")
                    if (appLocale.isBrazil) {
                        AttractPayBadge(Icons.Default.QrCode2, "PIX")
                    }
                }

                Spacer(Modifier.height(if (isCompactHeight) 2.dp else 4.dp))

                Button(
                    onClick = onStart,
                    modifier = Modifier
                        .widthIn(max = if (isCompactHeight) 520.dp else 640.dp)
                        .fillMaxWidth()
                        .height(if (isCompactHeight) 64.dp else 82.dp)
                        .graphicsLayer {
                            scaleX = ctaScale
                            scaleY = ctaScale
                        },
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ctaColor),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.TouchApp,
                        contentDescription = null,
                        tint = onCtaColor,
                        modifier = Modifier.size(if (isCompactHeight) 26.dp else 30.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = t("TOCAR PARA COMEÇAR", "TOUCH TO START"),
                        fontSize = if (isCompactHeight) 19.sp else 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = onCtaColor,
                        letterSpacing = 1.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun AttractPayBadge(icon: ImageVector, label: String) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color.White.copy(alpha = 0.16f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
