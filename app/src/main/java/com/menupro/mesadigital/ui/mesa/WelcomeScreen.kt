package com.menupro.mesadigital.ui.mesa

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.TableBar
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.menupro.mesadigital.ui.i18n.CustomerBrLanguageToggle
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.kioskColor
import com.menupro.mesadigital.ui.i18n.t
import com.menupro.mesadigital.ui.theme.AccentOrange
import com.menupro.mesadigital.ui.theme.Primary
import com.menupro.mesadigital.ui.theme.PrimaryVariant

@Composable
fun WelcomeScreen(
    initialTableNumber: Int = 1,
    onStartOrder: (customerName: String, tableNumber: Int) -> Unit,
    onStartTotemOrder: ((customerName: String, tableNumber: Int?, orderType: String) -> Unit)? = null
) {
    val appLocale = LocalAppLocale.current
    if (appLocale.isTotemMode) {
        TotemWelcomeContent(
            storeName = appLocale.nomeEstabelecimento,
            onStartTotemOrder = { name, tableNum, type ->
                if (onStartTotemOrder != null) {
                    onStartTotemOrder(name, tableNum, type)
                } else {
                    onStartOrder(name, tableNum ?: 1)
                }
            }
        )
        return
    }

    var customerName by remember { mutableStateOf("") }
    var tableNumber by remember { mutableIntStateOf(initialTableNumber.coerceIn(1, 30)) }
    val focusManager = LocalFocusManager.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(Primary, PrimaryVariant)
                )
            )
            .imePadding(),
        contentAlignment = Alignment.Center
    ) {
        CustomerBrLanguageToggle(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(16.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Card(
                modifier = Modifier
                    .widthIn(max = 500.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Restaurant,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = AccentOrange
                    )

                    Text(
                        text = t("Bem-vindo!", "Welcome!"),
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Text(
                        text = t("Digite seu nome para começar", "Enter your name to begin"),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    // Table number selector
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.TableBar,
                                contentDescription = null,
                                tint = AccentOrange
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = t("Mesa", "Table"),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { if (tableNumber > 1) tableNumber-- },
                                enabled = tableNumber > 1
                            ) {
                                Icon(Icons.Default.Remove, contentDescription = t("Diminuir mesa", "Decrease table"))
                            }
                            Text(
                                text = tableNumber.toString(),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                            IconButton(
                                onClick = { if (tableNumber < 30) tableNumber++ },
                                enabled = tableNumber < 30
                            ) {
                                Icon(Icons.Default.Add, contentDescription = t("Aumentar mesa", "Increase table"))
                            }
                        }
                    }

                    // Name input
                    OutlinedTextField(
                        value = customerName,
                        onValueChange = { customerName = it },
                        label = { Text(t("Seu nome", "Your name")) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = null
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                focusManager.clearFocus()
                                if (customerName.isNotBlank()) {
                                    onStartOrder(customerName.trim(), tableNumber)
                                }
                            }
                        )
                    )

                    // Start order button
                    Button(
                        onClick = {
                            if (customerName.isNotBlank()) {
                                onStartOrder(customerName.trim(), tableNumber)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        enabled = customerName.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentOrange)
                    ) {
                        Text(
                            text = t("Iniciar Pedido", "Start Order"),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }

                    Text(
                        text = t("ℹ️ Este tablet é exclusivo para pedidos", "ℹ️ This tablet is for ordering only"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
fun TotemWelcomeContent(
    storeName: String,
    onStartTotemOrder: (customerName: String, tableNumber: Int?, orderType: String) -> Unit,
    onBackToAttract: (() -> Unit)? = null
) {
    val appLocale = LocalAppLocale.current
    val brandAccent = kioskColor(appLocale.totemCorDestaque, "#EA580C")
    val ctaColor = kioskColor(appLocale.totemCorBotaoPrincipal, "#15803D")

    val content: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFFF8F9FA))
        ) {
            // Top bar: Back button + Store logo/name + BR-only language toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (onBackToAttract != null) {
                        Surface(
                            shape = CircleShape,
                            color = Color.White,
                            shadowElevation = 2.dp,
                            modifier = Modifier
                                .size(44.dp)
                                .clickable(onClick = onBackToAttract)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = t("Voltar", "Back"),
                                    tint = Color(0xFF18181B)
                                )
                            }
                        }
                    }
                    if (appLocale.totemLogoUrl.isNotBlank()) {
                        AsyncImage(
                            model = appLocale.totemLogoUrl,
                            contentDescription = storeName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                    }
                    Text(
                        text = storeName,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFF18181B)
                    )
                }

                CustomerBrLanguageToggle()
            }

            // Clean McDonald's-style 1-tap Eat In / Takeaway selection
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 28.dp, vertical = 96.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = t("Onde você vai comer hoje?", "Where are you eating today?"),
                    fontSize = 34.sp,
                    lineHeight = 40.sp,
                    fontWeight = FontWeight.Black,
                    color = Color(0xFF18181B),
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = t(
                        "Escolha uma opção para abrir o cardápio",
                        "Choose an option to start your order"
                    ),
                    fontSize = 16.sp,
                    color = Color(0xFF64748B),
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(36.dp))

                BoxWithConstraints(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
                    val stacked = maxWidth < 560.dp
                    if (stacked) {
                        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            KioskOrderTypeBigCard(
                                title = t("Comer Aqui", "Eat In"),
                                subtitle = t("Servimos ou retire no balcão", "Enjoy your meal inside"),
                                icon = Icons.Default.Restaurant,
                                accent = brandAccent,
                                onClick = { onStartTotemOrder("", null, "mesa") },
                                modifier = Modifier.fillMaxWidth().height(190.dp)
                            )
                            KioskOrderTypeBigCard(
                                title = t("Para Viagem", "Takeaway"),
                                subtitle = t("Embalado para levar", "Packed to go"),
                                icon = Icons.Default.ShoppingBag,
                                accent = ctaColor,
                                onClick = { onStartTotemOrder("", null, "para_levar") },
                                modifier = Modifier.fillMaxWidth().height(190.dp)
                            )
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            KioskOrderTypeBigCard(
                                title = t("Comer Aqui", "Eat In"),
                                subtitle = t("Aproveite aqui na loja", "Enjoy your meal inside"),
                                icon = Icons.Default.Restaurant,
                                accent = brandAccent,
                                onClick = { onStartTotemOrder("", null, "mesa") },
                                modifier = Modifier.weight(1f).height(250.dp)
                            )
                            KioskOrderTypeBigCard(
                                title = t("Para Viagem", "Takeaway"),
                                subtitle = t("Embalado para levar", "Packed to go"),
                                icon = Icons.Default.ShoppingBag,
                                accent = ctaColor,
                                onClick = { onStartTotemOrder("", null, "para_levar") },
                                modifier = Modifier.weight(1f).height(250.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (onBackToAttract != null) {
        KioskInactivityGuard(
            enabled = true,
            timeoutSeconds = appLocale.totemTempoInatividadeSegundos,
            ctaColor = ctaColor,
            onTimeoutReset = onBackToAttract,
            content = content
        )
    } else {
        content()
    }
}

@Composable
private fun KioskOrderTypeBigCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(26.dp),
        color = Color.White,
        shadowElevation = 6.dp,
        border = BorderStroke(2.dp, Color(0xFFE5E7EB))
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(40.dp)
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = title,
                fontSize = 26.sp,
                fontWeight = FontWeight.Black,
                color = Color(0xFF18181B),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                fontSize = 14.sp,
                color = Color(0xFF64748B),
                textAlign = TextAlign.Center
            )
        }
    }
}
