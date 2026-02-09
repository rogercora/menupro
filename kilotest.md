# MesaDigital Pro - Resumo Técnico

## O que é

Sistema Android completo para gestão de restaurantes com tablets, funcionando 100% offline na rede local WiFi.

---

## ✅ Implementado

### App Android

| Módulo | Status | Arquivos |
|--------|--------|----------|
| **Arquitetura base** | Completo | [`MesaDigitalApp.kt`](app/src/main/java/com/menupro/mesadigital/MesaDigitalApp.kt), [`NavHost.kt`](app/src/main/java/com/menupro/mesadigital/ui/navigation/NavHost.kt) |
| **Hilt DI** | Completo | [`DatabaseModule.kt`](app/src/main/java/com/menupro/mesadigital/di/DatabaseModule.kt), [`NetworkModule.kt`](app/src/main/java/com/menupro/mesadigital/di/NetworkModule.kt) |
| **Room Database** | Completo | [`MesaDigitalDatabase.kt`](app/src/main/java/com/menupro/mesadigital/data/local/MesaDigitalDatabase.kt), [`ProdutoEntity.kt`](app/src/main/java/com/menupro/mesadigital/data/local/entity/ProdutoEntity.kt) |
| **Room Entities** | Completo | [`Models.kt`](app/src/main/java/com/menupro/mesadigital/data/model/Models.kt) |
| **MQTT Service** | Parcial | [`MqttService.kt`](app/src/main/java/com/menupro/mesadigital/data/mqtt/MqttService.kt) |
| **Kiosk Mode**cial | [`BootReceiver.kt`](app | Par/src/main/java/com/menupro/mesadigital/kiosk/BootReceiver.kt), [`DeviceAdminReceiver.kt`](app/src/main/java/com/menupro/mesadigital/kiosk/DeviceAdminReceiver.kt) |
| **UI - Mesa** | Completo | [`WelcomeScreen.kt`](app/src/main/java/com/menupro/mesadigital/ui/mesa/WelcomeScreen.kt), [`MenuScreen.kt`](app/src/main/java/com/menupro/mesadigital/ui/mesa/MenuScreen.kt), [`MenuViewModel.kt`](app/src/main/java/com/menupro/mesadigital/ui/mesa/MenuViewModel.kt) |
| **UI - Carrinho** | Completo | [`CartScreen.kt`](app/src/main/java/com/menupro/mesadigital/ui/cart/CartScreen.kt), [`CartViewModel.kt`](app/src/main/java/com/menupro/mesadigital/ui/cart/CartViewModel.kt) |
| **UI - Pedidos** | Parcial | [`MyOrdersScreen.kt`](app/src/main/java/com/menupro/mesadigital/ui/orders/MyOrdersScreen.kt) |
| **UI - Garçom** | Parcial | [`CallWaiterDialog.kt`](app/src/main/java/com/menupro/mesadigital/ui/waiter/CallWaiterDialog.kt) |
| **Theme** | Completo | [`Color.kt`](app/src/main/java/com/menupro/mesadigital/ui/theme/Color.kt), [`Theme.kt`](app/src/main/java/com/menupro/mesadigital/ui/theme/Theme.kt), [`Type.kt`](app/src/main/java/com/menupro/mesadigital/ui/theme/Type.kt) |
| **API Client** | Completo | [`ApiClient.kt`](app/src/main/java/com/menupro/mesadigital/network/ApiClient.kt) |
| **Repository** | Completo | [`MenuRepository.kt`](app/src/main/java/com/menupro/mesadigital/repository/MenuRepository.kt) |

### Servidor Ktor

| Módulo | Status | Arquivos |
|--------|--------|----------|
| **Servidor base** | Completo | [`Application.kt`](server/src/main/kotlin/com/menupro/server/Application.kt) |
| **Database Factory** | Completo | [`DatabaseFactory.kt`](server/src/main/kotlin/com/menupro/server/database/DatabaseFactory.kt) |
| **Tables** | Completo | [`Tables.kt`](server/src/main/kotlin/com/menupro/server/database/tables/Tables.kt) |
| **DTOs** | Completo | [`DTOs.kt`](server/src/main/kotlin/com/menupro/server/models/DTOs.kt) |
| **CORS** | Completo | [`CORS.kt`](server/src/main/kotlin/com/menupro/server/plugins/CORS.kt) |
| **Routing** | Completo | [`Routing.kt`](server/src/main/kotlin/com/menupro/server/plugins/Routing.kt) |
| **Serialization** | Completo | [`Serialization.kt`](server/src/main/kotlin/com/menupro/server/plugins/Serialization.kt) |
| **Produtos Routes** | Completo | [`ProdutosRoutes.kt`](server/src/main/kotlin/com/menupro/server/routes/ProdutosRoutes.kt) |
| **Pedidos Routes** | Parcial | [`PedidosRoutes.kt`](server/src/main/kotlin/com/menupro/server/routes/PedidosRoutes.kt) |

### Database

| Recurso | Status | Arquivos |
|---------|--------|----------|
| **Schema PostgreSQL** | Completo | [`schema.sql`](database/schema.sql) |
| **Seed data** | Completo | [`seed.sql`](database/seed.sql) |

---

## ⚠️ Desafios Atuais

### 1. Autenticação JWT
- **Status**: Não implementado
- **Impacto**: Não é possível autenticar usuários (garçons, cozinha, caixa)
- **Solução**: Implementar plugin JWT no Ktor + lógica de login no app

### 2. Sync Engine (Room ↔ PostgreSQL)
- **Status**: Não implementado
- **Impacto**: Dados não sincronizam entre tablets e servidor
- **Solução**: Criar `SyncManager` com lógica de push/pull

### 3. MQTT Handlers Completos
- **Status**: Parcial implementado
- **Falta**: Notificações de pedido novo, status cozinha, alertas segurança
- **Solução**: Completar `MqttService.kt` no app e configurar topics no servidor

### 4. Detector Fuga Kiosk
- **Status**: Não implementado
- **Impacto**: Usuário pode sair do app nos tablets da mesa
- **Solução**: Implementar `onBackPressed`, `onUserLeaveHint`, timer de tentativas

### 5. Módulos UI Incompletos
- **Cozinha**: Fila de preparo, timers
- **Garçom**: Mapa de mesas
- **Caixa**: Pagamentos, split
- **Gerente**: Reservas, dashboard
- **Admin**: Gestão completa

---

## 📋 Próximos Passos

### Fase 1: Autenticação (Priority Alta)
- [ ] Implementar JWT no Ktor (`server/src/main/kotlin/com/menupro/server/plugins/Auth.kt`)
- [ ] Criar endpoint `/login` e `/register`
- [ ] Implementar login screen no app
- [ ] Proteger rotas do servidor

### Fase 2: Sync Engine (Priority Alta)
- [ ] Criar `SyncManager` no app
- [ ] Implementar push de pedidos para servidor
- [ ] Implementar pull de cardápio do servidor
- [ ] Tratar conflitos offline/online

### Fase 3: MQTT Completo (Priority Média)
- [ ] Configurar topics: `pedidos/novo`, `pedidos/status`, `alertas/garcom`
- [ ] Implementar handlers no app
- [ ] Configurar servidor para publicar eventos

### Fase 4: Kiosk Security (Priority Média)
- [ ] Implementar `LockTaskManager`
- [ ] Criar detector de tentativas de fuga
- [ ] Enviar alertas MQTT quando detectados

### Fase 5: Módulos UI (Priority Baixa)
- [ ] Cozinha: Fila + Timers
- [ ] Garçom: Mapa mesas
- [ ] Caixa: Pagamentos
- [ ] Gerente: Dashboard
- [ ] Admin: Gestão completa

---

## 🛠️ Comandos Úteis

```bash
# Build do app Android
./gradlew assembleDebug

# Build do servidor
cd server && ./gradlew build

# Executar servidor
cd server && ./gradlew run

# Lint
./gradlew lint
```

---

## 📁 Estrutura de Diretórios

```
menupro/
├── app/
│   ├── src/main/java/com/menupro/mesadigital/
│   │   ├── di/                    # Hilt modules
│   │   ├── data/                  # Data layer
│   │   │   ├── local/             # Room (entities, DAOs)
│   │   │   ├── model/             # Data models
│   │   │   └── mqtt/              # MQTT handlers
│   │   ├── repository/            # Repositories
│   │   ├── ui/                    # Compose screens
│   │   │   ├── mesa/              # Mesa screens
│   │   │   ├── cart/              # Cart screen
│   │   │   ├── orders/            # Orders screen
│   │   │   ├── waiter/            # Waiter dialog
│   │   │   ├── navigation/        # NavHost
│   │   │   └── theme/             # Material 3 theme
│   │   ├── kiosk/                 # Kiosk mode
│   │   └── network/               # API client
├── server/
│   └── src/main/kotlin/com/menupro/server/
│       ├── database/              # PostgreSQL setup
│       ├── models/                # DTOs
│       ├── plugins/               # Ktor plugins
│       └── routes/                # API routes
└── database/
    ├── schema.sql                 # PostgreSQL schema
    └── seed.sql                   # Seed data
```

---

## 🔑 Variáveis de Ambiente

### App (local.properties)
```
API_BASE_URL=http://192.168.1.100:8080
MQTT_BROKER_URL=tcp://192.168.1.100:1883
```

### Servidor (.env)
```
DB_URL=jdbc:postgresql://localhost:5432/menupro
DB_USER=postgres
DB_PASSWORD=senha
MQTT_HOST=localhost
```

---

## 📞 Contato do Desenvolvedor

Caso precise de ajuda ou tenha dúvidas, consulte:
- [`mesadigital-pro.md`](mesadigital-pro.md) - Plano de implementação completo
- [`README.md`](README.md) - Documentação geral
- Logs em `server/build_log*.txt`
