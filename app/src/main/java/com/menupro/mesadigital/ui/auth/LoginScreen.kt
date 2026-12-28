package com.menupro.mesadigital.ui.auth

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.menupro.mesadigital.BuildConfig
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
import com.menupro.mesadigital.ui.i18n.t

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    onLoginSuccess: () -> Unit,
    viewModel: LoginViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    var email by remember { mutableStateOf("") }
    var senha by remember { mutableStateOf("") }
    var senhaVisible by remember { mutableStateOf(false) }
    var showServerDialog by remember { mutableStateOf(false) }
    var serverUrlInput by remember { mutableStateOf(viewModel.getEffectiveServerUrl()) }
    var savedBanner by remember { mutableStateOf<String?>(null) }
    val appLocale = LocalAppLocale.current
    val focusManager = LocalFocusManager.current

    LaunchedEffect(showServerDialog) {
        if (showServerDialog) {
            serverUrlInput = viewModel.getCustomServerUrl() ?: viewModel.getEffectiveServerUrl()
        }
    }
    
    // Navigate on successful login
    LaunchedEffect(uiState.isLoggedIn) {
        if (uiState.isLoggedIn) {
            onLoginSuccess()
        }
    }
    
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF1A1A1A),
                        Color(0xFF121212),
                        Color(0xFF0D0D0D)
                    )
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
        ) {
            // Quick top bar: PT/EN switch + Server URL button (outside scroll area so touches are never intercepted)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        TextButton(
                            onClick = { AppLocaleManager.setLanguageQuick(false) },
                            colors = ButtonDefaults.textButtonColors(
                                containerColor = if (!appLocale.isEnglish) Color(0xFFFF6B35) else Color.Transparent,
                                contentColor = if (!appLocale.isEnglish) Color(0xFF1A1A1A) else Color.White
                            ),
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text("🇧🇷 PT", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        TextButton(
                            onClick = { AppLocaleManager.setLanguageQuick(true) },
                            colors = ButtonDefaults.textButtonColors(
                                containerColor = if (appLocale.isEnglish) Color(0xFFFF6B35) else Color.Transparent,
                                contentColor = if (appLocale.isEnglish) Color(0xFF1A1A1A) else Color.White
                            ),
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text("🇬🇧 EN", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(
                    onClick = { showServerDialog = true },
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = Color.White.copy(alpha = 0.08f),
                        contentColor = Color.White.copy(alpha = 0.85f)
                    )
                ) {
                    Icon(
                        Icons.Default.Dns,
                        contentDescription = t("Servidor", "Server"),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 32.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
            savedBanner?.let { msg ->
                Card(
                    modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1B5E20)),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(msg, color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { savedBanner = null }) {
                            Text("OK", color = Color.White)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            // ERROR MESSAGE AT TOP
            if (uiState.errorMessage != null) {
                Card(
                    modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = Color(0xFFFF4444)
                    ),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "⚠️ ${uiState.errorMessage}",
                            color = Color.White,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { viewModel.clearError() }) {
                            Text("✕", color = Color.White, fontSize = 18.sp)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

                // Logo/Title
                Text(
                    text = "🍽️",
                    fontSize = 56.sp
                )
                
                Spacer(modifier = Modifier.height(12.dp))
                
                Text(
                    text = "MesaDigital Pro",
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                
                Text(
                    text = t("Sistema de Gestão de Restaurantes", "Restaurant & Café Management"),
                    fontSize = 14.sp,
                    color = Color.White.copy(alpha = 0.7f)
                )
                
                Spacer(modifier = Modifier.height(28.dp))
                
                // Login Card
                Card(
                    modifier = Modifier
                        .widthIn(max = 460.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp)),
                    colors = CardDefaults.cardColors(
                        containerColor = Color.White.copy(alpha = 0.1f)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = t("Entrar", "Sign In"),
                            fontSize = 24.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                        
                        Spacer(modifier = Modifier.height(24.dp))
                        
                        // Email field
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text("Email") },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Email,
                                    contentDescription = "Email",
                                    tint = Color.White.copy(alpha = 0.7f)
                                )
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Email,
                                imeAction = ImeAction.Next
                            ),
                            keyboardActions = KeyboardActions(
                                onNext = { focusManager.moveFocus(FocusDirection.Down) }
                            ),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = Color(0xFFFF6B35),
                                unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                                focusedLabelColor = Color(0xFFFF6B35),
                                unfocusedLabelColor = Color.White.copy(alpha = 0.5f),
                                cursorColor = Color(0xFFFF6B35)
                            )
                        )
                        
                        Spacer(modifier = Modifier.height(16.dp))
                        
                        // Password field
                        OutlinedTextField(
                            value = senha,
                            onValueChange = { senha = it },
                            label = { Text(t("Senha", "Password")) },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Lock,
                                    contentDescription = t("Senha", "Password"),
                                    tint = Color.White.copy(alpha = 0.7f)
                                )
                            },
                            trailingIcon = {
                                IconButton(onClick = { senhaVisible = !senhaVisible }) {
                                    Icon(
                                        if (senhaVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (senhaVisible) t("Ocultar senha", "Hide password") else t("Mostrar senha", "Show password"),
                                        tint = Color.White.copy(alpha = 0.7f)
                                    )
                                }
                            },
                            visualTransformation = if (senhaVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    focusManager.clearFocus()
                                    viewModel.login(email, senha)
                                }
                            ),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = Color(0xFFFF6B35),
                                unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                                focusedLabelColor = Color(0xFFFF6B35),
                                unfocusedLabelColor = Color.White.copy(alpha = 0.5f),
                                cursorColor = Color(0xFFFF6B35)
                            )
                        )
                        
                        Spacer(modifier = Modifier.height(32.dp))
                        
                        // Login button
                        Button(
                            onClick = { viewModel.login(email, senha) },
                            enabled = email.isNotBlank() && senha.isNotBlank() && !uiState.isLoading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFFF6B35),
                                contentColor = Color(0xFF1A1A1A)
                            )
                        ) {
                            if (uiState.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    color = Color(0xFF1A1A1A),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text(
                                    text = t("Entrar", "Sign In"),
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
                
                Spacer(modifier = Modifier.height(24.dp))
                
            // Demo credentials hint (debug builds only)
            if (BuildConfig.DEBUG) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = Color(0xFFFF6B35).copy(alpha = 0.1f)
                    ),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (appLocale.isEnglish) {
                                "UK Demo: admin@londonmet.co.uk / admin123"
                            } else {
                                "Demo BR: admin@restaurante.com / admin123"
                            },
                            fontSize = 12.sp,
                            color = Color(0xFFFF6B35)
                        )
                        Text(
                            text = if (appLocale.isEnglish) {
                                "BR Demo: admin@restaurante.com / admin123"
                            } else {
                                "Demo UK: admin@londonmet.co.uk / admin123"
                            },
                            fontSize = 11.sp,
                            color = Color.White.copy(alpha = 0.6f)
                        )
                        Text(
                            text = "Super-Admin: superadmin@mesadigital.pro / admin123",
                            fontSize = 11.sp,
                            color = Color(0xFF80DEEA)
                        )
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(16.dp))
        }
        }
    }

    if (showServerDialog) {
        AlertDialog(
            onDismissRequest = { showServerDialog = false },
            containerColor = Color(0xFF1E1E1E),
            titleContentColor = Color.White,
            textContentColor = Color.White,
            title = { Text(t("Endereço do Servidor", "Server URL")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        t(
                            "Configure o IP do computador ou link HTTPS do túnel (ex.: http://192.168.1.10:8080).",
                            "Set your server LAN IP or tunnel HTTPS URL (e.g. http://192.168.1.10:8080)."
                        ),
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                    OutlinedTextField(
                        value = serverUrlInput,
                        onValueChange = { serverUrlInput = it },
                        label = { Text("URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFFFF6B35),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                            focusedLabelColor = Color(0xFFFF6B35),
                            unfocusedLabelColor = Color.White.copy(alpha = 0.5f)
                        )
                    )
                    Text(
                        t("Padrão: ${BuildConfig.API_BASE_URL}", "Default: ${BuildConfig.API_BASE_URL}"),
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.5f)
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        viewModel.saveCustomServerUrl(null) {
                            savedBanner = AppLocaleManager.t(
                                "Servidor restaurado para o padrão.",
                                "Server reset to default."
                            )
                            showServerDialog = false
                        }
                    }
                ) {
                    Text(t("Restaurar Padrão", "Reset"), color = Color(0xFFFFB74D))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.saveCustomServerUrl(serverUrlInput.trim()) {
                            savedBanner = AppLocaleManager.t(
                                "Servidor atualizado!",
                                "Server URL updated!"
                            )
                            showServerDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
                ) {
                    Text(t("Salvar", "Save"), color = Color(0xFF1A1A1A), fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}
