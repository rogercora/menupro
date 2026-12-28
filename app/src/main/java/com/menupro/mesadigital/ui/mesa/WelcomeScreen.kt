package com.menupro.mesadigital.ui.mesa

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.menupro.mesadigital.ui.i18n.CustomerBrLanguageToggle
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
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
private fun TotemWelcomeContent(
    storeName: String,
    onStartTotemOrder: (customerName: String, tableNumber: Int?, orderType: String) -> Unit
) {
    var selectedType by remember { mutableStateOf<String?>(null) } // "mesa" or "para_levar"
    var selectedTable by remember { mutableStateOf<Int?>(null) }
    var customerName by remember { mutableStateOf("") }
    val focusManager = LocalFocusManager.current
    val canStart = when (selectedType) {
        "para_levar" -> true
        "mesa" -> selectedTable != null
        else -> false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF141414), Color(0xFF1F1F1F))))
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
                    .widthIn(max = 760.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF222222)),
                elevation = CardDefaults.cardElevation(defaultElevation = 10.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    Text(
                        text = storeName,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = t("Onde você vai aproveitar seu pedido?", "Where are you enjoying your order?"),
                        fontSize = 16.sp,
                        color = Color.LightGray,
                        textAlign = TextAlign.Center
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        val eatInSelected = selectedType == "mesa"
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(130.dp)
                                .clickable { selectedType = "mesa" },
                            shape = RoundedCornerShape(18.dp),
                            color = if (eatInSelected) AccentOrange.copy(alpha = 0.22f) else Color(0xFF2C2C2C),
                            border = BorderStroke(if (eatInSelected) 2.5.dp else 1.dp, if (eatInSelected) AccentOrange else Color(0xFF424242))
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Default.Restaurant, contentDescription = null, tint = if (eatInSelected) AccentOrange else Color.White, modifier = Modifier.size(40.dp))
                                Spacer(Modifier.height(10.dp))
                                Text(t("Comer Aqui", "Eat In"), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                Text(t("Informe o nº da placa/mesa", "Table tent required"), fontSize = 12.sp, color = Color.LightGray)
                            }
                        }

                        val takeAwaySelected = selectedType == "para_levar"
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(130.dp)
                                .clickable {
                                    selectedType = "para_levar"
                                    selectedTable = null
                                },
                            shape = RoundedCornerShape(18.dp),
                            color = if (takeAwaySelected) Color(0xFF00ACC1).copy(alpha = 0.22f) else Color(0xFF2C2C2C),
                            border = BorderStroke(if (takeAwaySelected) 2.5.dp else 1.dp, if (takeAwaySelected) Color(0xFF00ACC1) else Color(0xFF424242))
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Default.ShoppingBag, contentDescription = null, tint = if (takeAwaySelected) Color(0xFF00ACC1) else Color.White, modifier = Modifier.size(40.dp))
                                Spacer(Modifier.height(10.dp))
                                Text(t("Para Levar", "Takeaway"), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                Text(t("Retirar no balcão", "Collect at counter"), fontSize = 12.sp, color = Color.LightGray)
                            }
                        }
                    }

                    // Mandatory table tent picker for Eat In
                    if (selectedType == "mesa") {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                t("Selecione o número da sua mesa / placa *", "Select your table / tent number *"),
                                color = if (selectedTable == null) Color(0xFFFFB74D) else Color(0xFF81C784),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(1..6, 7..12).forEach { rowRange ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                                    ) {
                                        rowRange.forEach { num ->
                                            val isSelected = selectedTable == num
                                            Surface(
                                                modifier = Modifier
                                                    .size(width = 64.dp, height = 48.dp)
                                                    .clickable { selectedTable = num },
                                                shape = RoundedCornerShape(10.dp),
                                                color = if (isSelected) AccentOrange else Color(0xFF2E2E2E),
                                                border = BorderStroke(1.dp, if (isSelected) AccentOrange else Color(0xFF454545))
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Text(
                                                        num.toString(),
                                                        color = Color.White,
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 17.sp
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (selectedType != null) {
                        OutlinedTextField(
                            value = customerName,
                            onValueChange = { customerName = it },
                            label = {
                                Text(t("Seu nome ou apelido (opcional)", "Your name (optional)"))
                            },
                            leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() })
                        )
                    }

                    Button(
                        onClick = {
                            val type = selectedType ?: return@Button
                            onStartTotemOrder(customerName.trim(), if (type == "mesa") selectedTable else null, type)
                        },
                        enabled = canStart,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(58.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentOrange)
                    ) {
                        Text(
                            t("Ver Cardápio", "Browse Menu"),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}
