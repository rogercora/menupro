package com.menupro.mesadigital.kiosk

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun KioskExitDialog(
    tableNumber: Int,
    onValidatePin: suspend (pin: String) -> Pair<Boolean, String?>,
    onValidateCredentials: suspend (email: String, senha: String) -> Pair<Boolean, String?>,
    onLockoutAlert: suspend (attempts: Int) -> Unit,
    onDismiss: () -> Unit,
    onAuthorized: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = PIN, 1 = Gerente/Admin
    var pin by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var senha by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var failedAttempts by remember { mutableIntStateOf(0) }
    var lockoutSeconds by remember { mutableIntStateOf(0) }

    LaunchedEffect(lockoutSeconds) {
        if (lockoutSeconds > 0) {
            delay(1000)
            lockoutSeconds -= 1
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isLoading) onDismiss() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = Color(0xFFFF6B35))
                Spacer(Modifier.width(8.dp))
                Text("Saída do Modo Kiosk • Mesa $tableNumber", color = Color.White, fontSize = 18.sp)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0; errorMessage = null },
                        text = { Text("PIN da Equipe") },
                        icon = { Icon(Icons.Default.Pin, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1; errorMessage = null },
                        text = { Text("Gerente / Admin") },
                        icon = { Icon(Icons.Default.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    )
                }

                if (selectedTab == 0) {
                    Text(
                        "Digite o PIN numérico da equipe (4 a 6 dígitos) para destravar ou sair da mesa.",
                        fontSize = 12.sp,
                        color = Color.LightGray
                    )
                    if (lockoutSeconds > 0) {
                        Text(
                            "Muitas tentativas incorretas. Aguarde ${lockoutSeconds}s ou use a aba Gerente / Admin.",
                            fontSize = 12.sp,
                            color = Color(0xFFFF5252),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { value ->
                            if (value.length <= 6 && value.all { it.isDigit() }) {
                                pin = value
                                errorMessage = null
                            }
                        },
                        label = { Text("PIN da Equipe") },
                        singleLine = true,
                        enabled = !isLoading && lockoutSeconds == 0,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text(
                        "Fallback de segurança: entre com o email e senha de um Gerente ou Admin.",
                        fontSize = 12.sp,
                        color = Color.LightGray
                    )
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it; errorMessage = null },
                        label = { Text("Email Gerente/Admin") },
                        singleLine = true,
                        enabled = !isLoading,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = senha,
                        onValueChange = { senha = it; errorMessage = null },
                        label = { Text("Senha") },
                        singleLine = true,
                        enabled = !isLoading,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                errorMessage?.let { err ->
                    Text(err, color = Color(0xFFFF5252), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    scope.launch {
                        isLoading = true
                        errorMessage = null
                        if (selectedTab == 0) {
                            val (ok, msg) = onValidatePin(pin)
                            if (ok) {
                                isLoading = false
                                onAuthorized()
                            } else {
                                failedAttempts += 1
                                pin = ""
                                if (failedAttempts >= 3) {
                                    lockoutSeconds = 60
                                    errorMessage = "3 tentativas incorretas. Bloqueado por 60s e alerta enviado!"
                                    onLockoutAlert(failedAttempts)
                                } else {
                                    errorMessage = (msg ?: "PIN incorreto.") + " (Tentativa $failedAttempts/3)"
                                }
                                isLoading = false
                            }
                        } else {
                            val (ok, msg) = onValidateCredentials(email.trim(), senha)
                            isLoading = false
                            if (ok) {
                                onAuthorized()
                            } else {
                                errorMessage = msg ?: "Credenciais inválidas."
                            }
                        }
                    }
                },
                enabled = !isLoading && if (selectedTab == 0) {
                    lockoutSeconds == 0 && pin.length in 4..6
                } else {
                    email.isNotBlank() && senha.isNotBlank()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B35))
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Text("Destravar", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isLoading) {
                Text("Cancelar", color = Color.Gray)
            }
        }
    )
}

