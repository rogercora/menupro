# MesaDigital Pro - Plano de Implementação
**Autenticação JWT + MQTT Real-time + Kiosk Mode + Apps Multi-Perfil**

---

## 📋 Visão Geral

**Tipo de Projeto:** MOBILE (Android - Jetpack Compose + Kotlin)  
**Backend:** Ktor Server + PostgreSQL + MQTT Broker (Mosquitto)

### Objetivo
Implementar autenticação JWT com 6 perfis de usuário, sistema de notificações real-time via MQTT, modo Kiosk (lock do tablet da mesa), e apps específicos para Cozinha e Garçom.

### Critérios de Sucesso
- [ ] Autenticação JWT funcionando para todos os 6 perfis
- [ ] MQTT broker configurado com latência < 100ms
- [ ] Tablet em modo Kiosk não permite saída do app
- [ ] Pedido flui em tempo real: Mesa → Cozinha → Garçom
- [ ] Alertas de segurança (tentativas de fuga) chegam no tablet do garçom

---

## 🏗️ Arquitetura do Sistema

```mermaid
graph TD
    A[Tablet Mesa - Kiosk] -->|WiFi Local| B[Servidor Ktor]
    C[Tablet Cozinha] -->|WiFi Local| B
    D[Tablet Garçom] -->|WiFi Local| B
    B --> E[PostgreSQL]
    B --> F[MQTT Broker]
    F -->|Real-time| A
    F -->|Real-time| C
    F -->|Real-time| D
```

---

## 🔐 Fase 1: Autenticação JWT (P0)

### 1.1 Backend - Schema de Usuários

**Arquivo:** `database/auth_schema.sql`

Criar tabela de usuários com perfis:

```sql
-- Tabela de usuários
CREATE TABLE IF NOT EXISTS usuarios (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    loja_id UUID NOT NULL REFERENCES lojas(id),
    nome VARCHAR(255) NOT NULL,
    email VARCHAR(255) UNIQUE NOT NULL,
    senha_hash VARCHAR(255) NOT NULL,
    perfil VARCHAR(20) NOT NULL CHECK (perfil IN ('mesa', 'garcom', 'cozinha', 'caixa', 'gerente', 'admin')),
    ativo BOOLEAN DEFAULT true,
    ultimo_acesso TIMESTAMP,
    created_at TIMESTAMP DEFAULT NOW()
);

CREATE INDEX idx_usuarios_email ON usuarios(email);
CREATE INDEX idx_usuarios_loja_perfil ON usuarios(loja_id, perfil);

-- Tabela de sessões JWT (para revogação)
CREATE TABLE IF NOT EXISTS sessoes_jwt (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    usuario_id UUID NOT NULL REFERENCES usuarios(id),
    token_hash VARCHAR(255) NOT NULL,
    expira_em TIMESTAMP NOT NULL,
    dispositivo_info TEXT,
    created_at TIMESTAMP DEFAULT NOW()
);

CREATE INDEX idx_sessoes_token ON sessoes_jwt(token_hash);
CREATE INDEX idx_sessoes_expiracao ON sessoes_jwt(expira_em);
```

### 1.2 Backend - Dependências JWT

**Arquivo:** `server/build.gradle.kts`

Adicionar dependências:

```kotlin
// JWT Authentication
implementation("io.ktor:ktor-server-auth:$ktorVersion")
implementation("io.ktor:ktor-server-auth-jwt:$ktorVersion")

// Password Hashing
implementation("org.mindrot:jbcrypt:0.4")
```

### 1.3 Backend - Modelos e DTOs

**Arquivo:** `server/src/main/kotlin/com/menupro/server/models/AuthModels.kt`

```kotlin
@Serializable
data class LoginRequest(
    val email: String,
    val senha: String
)

@Serializable
data class LoginResponse(
    val token: String,
    val usuario: UsuarioDTO
)

@Serializable
data class UsuarioDTO(
    val id: String,
    val nome: String,
    val email: String,
    val perfil: String,
    val lojaId: String
)
```

### 1.4 Backend - Configuração JWT

**Arquivo:** `server/src/main/kotlin/com/menupro/server/plugins/Authentication.kt`

```kotlin
fun Application.configureAuth() {
    val jwtSecret = System.getenv("JWT_SECRET") ?: "mesa-digital-secret-2024"
    val jwtIssuer = "mesadigital-pro"
    val jwtAudience = "mesadigital-users"
    
    install(Authentication) {
        jwt("auth-jwt") {
            verifier(
                JWT.require(Algorithm.HMAC256(jwtSecret))
                    .withIssuer(jwtIssuer)
                    .withAudience(jwtAudience)
                    .build()
            )
            validate { credential ->
                if (credential.payload.getClaim("userId").asString() != "") {
                    JWTPrincipal(credential.payload)
                } else null
            }
        }
    }
}
```

### 1.5 Backend - Endpoints de Autenticação

**Arquivo:** `server/src/main/kotlin/com/menupro/server/routes/AuthRoutes.kt`

```kotlin
fun Route.authRoutes() {
    post("/api/auth/login") {
        val request = call.receive<LoginRequest>()
        // Validar credenciais
        // Gerar token JWT
        // Retornar LoginResponse
    }
    
    authenticate("auth-jwt") {
        get("/api/auth/me") {
            // Retornar dados do usuário logado
        }
        
        post("/api/auth/logout") {
            // Invalidar token (adicionar em blacklist)
        }
    }
}
```

### 1.6 Android - Modelos

**Arquivo:** `app/src/main/java/com/menupro/mesadigital/data/model/AuthModels.kt`

```kotlin
data class LoginRequest(
    val email: String,
    val senha: String
)

data class LoginResponse(
    val token: String,
    val usuario: UsuarioDTO
)

data class UsuarioDTO(
    val id: String,
    val nome: String,
    val email: String,
    val perfil: String, // mesa, garcom, cozinha, caixa, gerente, admin
    val lojaId: String
)

enum class UserProfile {
    MESA, GARCOM, COZINHA, CAIXA, GERENTE, ADMIN
}
```

### 1.7 Android - DataStore para Token

**Arquivo:** `app/src/main/java/com/menupro/mesadigital/data/local/AuthDataStore.kt`

```kotlin
@Singleton
class AuthDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val dataStore = context.dataStore
    
    suspend fun saveToken(token: String) {
        dataStore.edit { prefs ->
            prefs[TOKEN_KEY] = token
        }
    }
    
    fun getToken(): Flow<String?> {
        return dataStore.data.map { prefs ->
            prefs[TOKEN_KEY]
        }
    }
    
    suspend fun clearToken() {
        dataStore.edit { it.clear() }
    }
    
    companion object {
        private val TOKEN_KEY = stringPreferencesKey("auth_token")
    }
}
```

### 1.8 Android - Atualizar ApiClient com JWT

**Arquivo:** `app/src/main/java/com/menupro/mesadigital/network/ApiClient.kt`

Adicionar interceptor de autenticação:

```kotlin
install(Auth) {
    bearer {
        loadTokens {
            // Carregar token do DataStore
            BearerTokens(authDataStore.getToken().first() ?: "", "")
        }
    }
}
```

### 1.9 Android - Tela de Login

**Arquivo:** `app/src/main/java/com/menupro/mesadigital/ui/auth/LoginScreen.kt`

```kotlin
@Composable
fun LoginScreen(
    onLoginSuccess: (UserProfile) -> Unit
) {
    // Interface de login específica para cada perfil
    // Mesa: Login automático (sem senha)
    // Outros perfis: Email + Senha
}
```

---

## 📡 Fase 2: MQTT Real-time (P1)

### 2.1 Servidor - Instalar Mosquitto

**Sistema:** Linux/Raspberry Pi

```bash
# Instalar MQTT Broker
sudo apt update
sudo apt install mosquitto mosquitto-clients

# Configurar (arquivo /etc/mosquitto/mosquitto.conf)
listener 1883
allow_anonymous true
max_queued_messages 1000
persistence true
persistence_location /var/lib/mosquitto/

# Iniciar serviço
sudo systemctl enable mosquitto
sudo systemctl start mosquitto
```

### 2.2 Servidor - Publicar Eventos MQTT

**Arquivo:** `server/src/main/kotlin/com/menupro/server/mqtt/MqttPublisher.kt`

```kotlin
object MqttPublisher {
    private val client: MqttClient by lazy {
        MqttClient("tcp://localhost:1883", "ktor-server")
    }
    
    fun publishNewOrder(lojaId: String, pedidoId: String, payload: String) {
        val topic = "restaurant/$lojaId/orders/new"
        client.publish(topic, MqttMessage(payload.toByteArray()))
    }
    
    fun publishOrderStatus(lojaId: String, pedidoId: String, status: String) {
        val topic = "restaurant/$lojaId/orders/$pedidoId/status"
        client.publish(topic, MqttMessage(status.toByteArray()))
    }
    
    fun publishTableAlert(lojaId: String, mesaId: String, alert: String) {
        val topic = "restaurant/$lojaId/table/$mesaId/alert"
        client.publish(topic, MqttMessage(alert.toByteArray()))
    }
}
```

### 2.3 Android - Integrar MQTT Service

**Arquivo:** `app/src/main/java/com/menupro/mesadigital/data/mqtt/MqttManager.kt`

```kotlin
@Singleton
class MqttManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val authDataStore: AuthDataStore
) {
    fun startMqttService() {
        val intent = Intent(context, MqttService::class.java)
        context.startForegroundService(intent)
    }
    
    fun publishWaiterCall(mesaId: String, message: String) {
        // Publicar chamada de garçom
    }
    
    fun publishSecurityAlert(mesaId: String, alertType: String) {
        // Publicar alerta de segurança
    }
}
```

### 2.4 Android - ViewModel com MQTT

**Arquivo:** `app/src/main/java/com/menupro/mesadigital/ui/orders/MyOrdersViewModel.kt`

```kotlin
@HiltViewModel
class MyOrdersViewModel @Inject constructor(
    private val mqttManager: MqttManager,
    private val repository: MenuRepository
) : ViewModel() {
    
    private val _orderStatus = MutableStateFlow<String>("pendente")
    val orderStatus = _orderStatus.asStateFlow()
    
    init {
        // Inscrever em tópico de status de pedidos
        mqttManager.subscribeToOrderStatusUpdates { orderId, status ->
            _orderStatus.value = status
        }
    }
}
```

---

## 🔒 Fase 3: Modo Kiosk (P2)

### 3.1 Android - Permissões

**Arquivo:** `app/src/main/AndroidManifest.xml`

```xml
<!-- Device Admin -->
<uses-permission android:name="android.permission.BIND_DEVICE_ADMIN" />
<uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />

<application>
    <!-- Device Admin Receiver -->
    <receiver
        android:name=".kiosk.DeviceAdminReceiver"
        android:permission="android.permission.BIND_DEVICE_ADMIN"
        android:exported="true">
        <meta-data
            android:name="android.app.device_admin"
            android:resource="@xml/device_admin_policies" />
        <intent-filter>
            <action android:name="android.app.action.DEVICE_ADMIN_ENABLED" />
        </intent-filter>
    </receiver>
    
    <!-- Boot Receiver (iniciar app ao ligar) -->
    <receiver
        android:name=".kiosk.BootReceiver"
        android:enabled="true"
        android:exported="true">
        <intent-filter>
            <action android:name="android.intent.action.BOOT_COMPLETED" />
        </intent-filter>
    </receiver>
</application>
```

### 3.2 Android - Device Admin Policies

**Arquivo:** `app/src/main/res/xml/device_admin_policies.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<device-admin>
    <uses-policies>
        <limit-password />
        <watch-login />
        <force-lock />
    </uses-policies>
</device-admin>
```

### 3.3 Android - KioskManager

**Arquivo:** `app/src/main/java/com/menupro/mesadigital/kiosk/KioskManager.kt`

```kotlin
@Singleton
class KioskManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mqttManager: MqttManager
) {
    private val devicePolicyManager = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private var backPressCount = 0
    private var lastBackPressTime = 0L
    
    fun enableKioskMode(activity: Activity) {
        if (devicePolicyManager.isDeviceOwnerApp(context.packageName)) {
            devicePolicyManager.addUserRestriction(
                DeviceAdminReceiver.getComponentName(context),
                UserManager.DISALLOW_SAFE_BOOT
            )
            activity.startLockTask()
        }
    }
    
    fun handleBackPress(mesaId: String): Boolean {
        val currentTime = System.currentTimeMillis()
        
        if (currentTime - lastBackPressTime < 2000) {
            backPressCount++
        } else {
            backPressCount = 1
        }
        
        lastBackPressTime = currentTime
        
        return when (backPressCount) {
            1 -> {
                // Primeira tentativa: Mensagem educativa
                false
            }
            2 -> {
                // Segunda tentativa: Alerta para garçom
                mqttManager.publishSecurityAlert(mesaId, "back_button_attempt")
                false
            }
            else -> {
                // 3+ tentativas: Bloquear e alertar gerente
                mqttManager.publishSecurityAlert(mesaId, "multiple_escape_attempts")
                false
            }
        }
    }
}
```

### 3.4 Android - Atualizar MainActivity

**Arquivo:** `app/src/main/java/com/menupro/mesadigital/ui/MainActivity.kt`

```kotlin
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    
    @Inject lateinit var kioskManager: KioskManager
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Habilitar modo Kiosk se perfil = MESA
        val userProfile = getUserProfile() // De AuthDataStore
        if (userProfile == UserProfile.MESA) {
            kioskManager.enableKioskMode(this)
        }
        
        setContent {
            MesaDigitalTheme {
                AppNavigation()
            }
        }
    }
    
    override fun onBackPressed() {
        val mesaId = getCurrentMesaId()
        if (!kioskManager.handleBackPress(mesaId)) {
            // Não permite voltar
            return
        }
    }
    
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Detector de Home/Recentes
        val mesaId = getCurrentMesaId()
        kioskManager.handleHomePress(mesaId)
    }
}
```

---

## 📱 Fase 4: Apps Multi-Perfil (P3)

### 4.1 Estratégia: Build Variants

**Arquivo:** `app/build.gradle.kts`

```kotlin
android {
    ...
    buildTypes {
        ...
    }
    
    flavorDimensions += "profile"
    productFlavors {
        create("mesa") {
            dimension = "profile"
            applicationIdSuffix = ".mesa"
            versionNameSuffix = "-mesa"
        }
        create("cozinha") {
            dimension = "profile"
            applicationIdSuffix = ".cozinha"
            versionNameSuffix = "-cozinha"
        }
        create("garcom") {
            dimension = "profile"
            applicationIdSuffix = ".garcom"
            versionNameSuffix = "-garcom"
        }
        create("admin") {
            dimension = "profile"
            applicationIdSuffix = ".admin"
            versionNameSuffix = "-admin"
        }
    }
}
```

### 4.2 Tela da Cozinha

**Arquivo:** `app/src/main/java/com/menupro/mesadigital/ui/cozinha/KitchenScreen.kt`

```kotlin
@Composable
fun KitchenScreen(
    viewModel: KitchenViewModel = hiltViewModel()
) {
    val orders by viewModel.pendingOrders.collectAsState()
    
    LazyColumn {
        items(orders) { order ->
            KitchenOrderCard(
                order = order,
                onStartPreparing = { viewModel.startPreparing(it) },
                onMarkReady = { viewModel.markReady(it) }
            )
        }
    }
}
```

### 4.3 Tela do Garçom

**Arquivo:** `app/src/main/java/com/menupro/mesadigital/ui/garcom/WaiterScreen.kt`

```kotlin
@Composable
fun WaiterScreen(
    viewModel: WaiterViewModel = hiltViewModel()
) {
    val tables by viewModel.tables.collectAsState()
    val alerts by viewModel.securityAlerts.collectAsState()
    
    Column {
        // Mapa de mesas
        TablesMapView(tables)
        
        // Lista de alertas
        AlertsList(alerts)
        
        // Pedidos prontos para entregar
        ReadyOrdersList()
    }
}
```

---

## ✅ Plano de Verificação

### 1. Testes Automatizados

#### 1.1 Backend - Unit Tests

**Comando:**
```bash
cd server
./gradlew test
```

**Testes a criar:**
- `AuthRoutesTest.kt`: Login, logout, validação JWT
- `MqttPublisherTest.kt`: Publicação de mensagens

#### 1.2 Android - Unit Tests

**Comando:**
```bash
./gradlew test
```

**Testes a criar:**
- `AuthDataStoreTest.kt`: Salvamento e leitura de token
- `KioskManagerTest.kt`: Lógica de detecção de tentativas de fuga

### 2. Testes de Integração

#### 2.1 MQTT Latência

**Script:** `.agent/skills/mobile-design/scripts/mqtt_latency_test.py`

```python
# Testar latência do MQTT
# Objetivo: < 100ms
```

**Comando:**
```bash
python .agent/skills/mobile-design/scripts/mqtt_latency_test.py tcp://192.168.1.100:1883
```

#### 2.2 JWT Authentication

**Ferramenta:** Postman / curl

```bash
# Login
curl -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"garcom@mesa.com","senha":"123456"}'

# Usar token em endpoint protegido
curl http://localhost:8080/api/auth/me \
  -H "Authorization: Bearer <TOKEN>"
```

### 3. Testes Manuais

#### 3.1 Modo Kiosk

**Pré-requisito:** Tablet Android com factory reset

**Passos:**
1. Instalar APK mesa debug no tablet
2. Configurar device owner via ADB:
   ```bash
   adb shell dpm set-device-owner com.menupro.mesadigital.debug/.kiosk.DeviceAdminReceiver
   ```
3. Abrir app
4. Fazer login como perfil "Mesa"
5. **Teste 1:** Pressionar botão "Voltar" 1x → Deve mostrar mensagem educativa
6. **Teste 2:** Pressionar botão "Voltar" 2x → Deve enviar alerta MQTT para garçom
7. **Teste 3:** Pressionar botão "Home" → App deve voltar automaticamente
8. **Sucesso:** Tablet não sai do app em nenhuma tentativa

#### 3.2 Fluxo Real-time Mesa → Cozinha

**Dispositivos:** 2 tablets (ou 1 tablet + 1 emulador)

**Passos:**
1. Tablet 1: Login como "Mesa", fazer pedido
2. Tablet 2: Login como "Cozinha"
3. **Verificar:** Pedido aparece na fila da cozinha em < 1 segundo
4. Tablet 2: Marcar pedido como "Em preparo"
5. Tablet 1: **Verificar:** Status atualiza para "Em preparo" em < 1 segundo
6. Tablet 2: Marcar como "Pronto"
7. **Verificar:** Garçom recebe notificação (se tablet 3 disponível)

#### 3.3 Build Variants

**Passos:**
1. Build APK mesa: `./gradlew assembleMesaDebug`
2. Build APK cozinha: `./gradlew assembleCozinhaDebug`
3. Build APK garcom: `./gradlew assembleGarcomDebug`
4. Instalar os 3 APKs no mesmo tablet
5. **Verificar:** Cada app mostra apenas as telas do seu perfil

### 4. Lint & Security

```bash
# Lint check
./gradlew lint

# Security scan (se disponível)
python .agent/skills/vulnerability-scanner/scripts/security_scan.py .
```

---

## 📦 Estrutura de Arquivos

### Backend (server/)

```
server/
├── src/main/kotlin/com/menupro/server/
│   ├── plugins/
│   │   └── Authentication.kt        [NOVO]
│   ├── models/
│   │   └── AuthModels.kt            [NOVO]
│   ├── routes/
│   │   └── AuthRoutes.kt            [NOVO]
│   ├── mqtt/
│   │   └── MqttPublisher.kt         [NOVO]
│   └── database/
│       └── tables/
│           └── Tables.kt            [MODIFICAR - adicionar Usuarios]
└── build.gradle.kts                 [MODIFICAR - deps JWT]
```

### Android (app/)

```
app/
├── src/main/java/com/menupro/mesadigital/
│   ├── data/
│   │   ├── local/
│   │   │   └── AuthDataStore.kt     [NOVO]
│   │   ├── model/
│   │   │   └── AuthModels.kt        [NOVO]
│   │   └── mqtt/
│   │       ├── MqttManager.kt       [NOVO]
│   │       └── MqttService.kt       [MODIFICAR]
│   ├── kiosk/
│   │   ├── KioskManager.kt          [NOVO]
│   │   ├── DeviceAdminReceiver.kt   [MODIFICAR]
│   │   └── BootReceiver.kt          [MODIFICAR]
│   ├── ui/
│   │   ├── auth/
│   │   │   ├── LoginScreen.kt       [NOVO]
│   │   │   └── LoginViewModel.kt    [NOVO]
│   │   ├── cozinha/
│   │   │   ├── KitchenScreen.kt     [NOVO]
│   │   │   └── KitchenViewModel.kt  [NOVO]
│   │   ├── garcom/
│   │   │   ├── WaiterScreen.kt      [NOVO]
│   │   │   └── WaiterViewModel.kt   [NOVO]
│   │   └── MainActivity.kt          [MODIFICAR]
│   └── network/
│       └── ApiClient.kt             [MODIFICAR - JWT interceptor]
└── build.gradle.kts                 [MODIFICAR - build variants]
```

### Database

```
database/
├── schema.sql                       [MODIFICAR se existir]
├── auth_schema.sql                  [NOVO]
└── seed.sql                         [MODIFICAR - seed users]
```

---

## 🎯 Ordem de Implementação

### Sprint 1: Autenticação (3-5 dias)
1. ✅ Criar schema SQL de usuários
2. ✅ Configurar JWT no backend
3. ✅ Criar endpoints de auth
4. ✅ Implementar AuthDataStore no Android
5. ✅ Criar tela de login
6. ✅ Testar fluxo completo

### Sprint 2: MQTT Real-time (2-3 dias)
1. ✅ Instalar e configurar Mosquitto
2. ✅ Implementar MqttPublisher no backend
3. ✅ Integrar MqttService no Android
4. ✅ Testar latência < 100ms
5. ✅ Atualizar telas para usar MQTT

### Sprint 3: Kiosk Mode (2-3 dias)
1. ✅ Configurar permissões e policies
2. ✅ Implementar KioskManager
3. ✅ Atualizar MainActivity
4. ✅ Testar em tablet físico
5. ✅ Ajustar detecção de tentativas

### Sprint 4: Apps Multi-Perfil (3-4 dias)
1. ✅ Configurar build variants
2. ✅ Criar tela da Cozinha
3. ✅ Criar tela do Garçom
4. ✅ Testar cada variant
5. ✅ Documentar processo de build

---

## ⚠️ Pontos de Atenção

### Segurança
- **JWT_SECRET** deve ser forte e em variável de ambiente
- Senhas devem usar BCrypt (nunca plaintext)
- MQTT sem TLS é OK para rede local, mas considerar TLS para produção

### Performance
- MQTT deve ter QoS 1 (pelo menos uma entrega)
- Token JWT deve expirar (ex: 24h) e ter refresh token
- Kiosk mode deve ser testado em hardware real (não emulador)

### UX
- Mesa: Login automático ou com código de mesa (sem senha)
- Outros perfis: Login tradicional (email + senha)
- Feedback visual imediato ao enviar pedido (não esperar MQTT)

---

## 🚀 Done When

- [ ] **Auth:** Login funciona para todos os 6 perfis
- [ ] **Auth:** Token JWT válido acessa endpoints protegidos
- [ ] **MQTT:** Broker Mosquitto rodando e acessível na rede
- [ ] **MQTT:** Pedido flui em tempo real: Mesa → Cozinha < 1s
- [ ] **MQTT:** Alerta de segurança chega no tablet do garçom < 1s
- [ ] **Kiosk:** Tablet não sai do app com botões hardware
- [ ] **Kiosk:** Alertas de tentativa de fuga são enviados via MQTT
- [ ] **Multi-Perfil:** 3 APKs instalados no mesmo tablet (mesa, cozinha, garcom)
- [ ] **Tests:** Unit tests passando (`./gradlew test`)
- [ ] **Lint:** Sem erros críticos (`./gradlew lint`)

---

## 📚 Próximas Fases (Futuro)

- **Fase 5:** Integração Firebase (backup quando online)
- **Fase 6:** Impressora térmica ESC/POS
- **Fase 7:** Gestão de delivery (integração iFood)
- **Fase 8:** Sistema de fidelidade
