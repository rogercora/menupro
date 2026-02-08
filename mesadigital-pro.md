# MesaDigital Pro - Plano de Implementação

## 1. Visão Geral

**Tipo de Projeto:** MOBILE (Android nativo com Kotlin)
**Arquitetura:** Cliente-Servidor local (WiFi) + Sync nuvem
**Diferencial:** Sistema 100% digital, kiosk mode com monitoramento, multi-idioma, integração delivery

### Problema a Resolver
Sistema completo de gestão de restaurante com tablets Android, funcionando 100% offline na rede local WiFi, com sync para nuvem quando online.

---

## 2. Arquitetura do Sistema

```
┌─────────────────────────────────────────────────────┐
│               TABLETS ANDROID                        │
│  Room (SQLite) - Cache local das sessões            │
└───────────────────────┬─────────────────────────────┘
                        │ WiFi Local
┌───────────────────────▼─────────────────────────────┐
│            SERVIDOR LOCAL (Raspberry Pi/PC)          │
│  ┌─────────────────────────────────────────────────┐│
│  │  PostgreSQL 14+ (Banco Principal)               ││
│  │  MQTT Broker (Mosquitto) - Notificações         ││
│  │  Kotlin/Ktor API Server                          ││
│  └─────────────────────────────────────────────────┘│
└───────────────────────┬─────────────────────────────┘
                        │ Internet (quando disponível)
┌───────────────────────▼─────────────────────────────┐
│              NUVEM (Backup)                          │
│  Firebase (Backup, Analytics)                        │
└─────────────────────────────────────────────────────┘
```

---

## 3. Stack Tecnológico

| Camada | Tecnologia | Justificativa |
|--------|------------|---------------|
| **UI** | Jetpack Compose | UI declarativa moderna, performance |
| **Arquitetura** | MVVM + MVI | Separação clara, testabilidade |
| **DI** | Hilt | Padrão Android, integração Jetpack |
| **Async** | Kotlin Coroutines + Flow | Reatividade, performance |
| **Banco Local** | Room (SQLite) | Cache offline nos tablets |
| **Banco Servidor** | PostgreSQL 14+ | Robusto, JSONB, triggers |
| **Mensageria** | MQTT (Mosquitto) | Real-time < 100ms |
| **API Local** | Ktor | Kotlin nativo, leve |
| **Kiosk Mode** | Device Owner + AdminReceiver | Controle total do tablet |

---

## 4. Módulos do Sistema (8 Agents)

### 4.1 Core Infrastructure (agent_core_infra)
- PostgreSQL + Configurações
- MQTT Broker setup
- Room sync engine
- Backup automático Firebase

### 4.2 Auth & Security (agent_auth_seguranca)
| Perfil | Permissões |
|--------|------------|
| `cliente_mesa` | Pedidos na mesa, ver status |
| `garcom` | Atender mesas, ver alertas |
| `cheff` | Fila cozinha, status preparo |
| `caixa` | Pagamentos, fechamento |
| `gerente` | Operação, descontos, reservas |
| `admin` | Configurações, cardápio, integrações |

### 4.3 Mesa/Pedido (agent_mesa_pedido) - KIOSK
- Interface 100% travada
- Cardápio visual interativo
- Pedidos por nome do cliente
- Status real-time
- Divisão de conta

### 4.4 Cozinha (agent_cozinha_fila)
- Filas visuais: MESA (verde) / DELIVERY (laranja)
- Timer de preparo
- Impressão ESC/POS
- Notificações MQTT

### 4.5 Garçom (agent_garcom_mobilidade)
- Mapa de mesas real-time
- Alertas de segurança (kiosk)
- Lista pedidos prontos

### 4.6 Caixa (agent_caixa_pagamento)
- Split de pagamento
- Múltiplas formas: dinheiro, cartão, Pix
- Gorjeta com pool entre garçons

### 4.7 Gerente (agent_gerente_operacao)
- Mapa reservas
- Cancelamentos + justificativa
- Dashboard operacional

### 4.8 Admin (agent_admin_master)
- Gestão cardápio completa
- Gestão usuários
- Integrações (iFood, WhatsApp)
- Fidelidade configurável

---

## 5. Schema PostgreSQL (23 Tabelas)

> [!IMPORTANT]
> O schema completo foi fornecido na especificação. Principais tabelas:

| Categoria | Tabelas |
|-----------|---------|
| **Core** | `lojas`, `usuarios`, `configuracoes_sistema` |
| **Mesas** | `mesas`, `clientes_mesa`, `reservas` |
| **Cardápio** | `categorias`, `produtos`, `variacoes`, `opcoes_variacao` |
| **Pedidos** | `pedidos`, `itens_pedido`, `fila_cozinha` |
| **Pagamento** | `pagamentos`, `gorjetas` |
| **Delivery** | `entregadores`, `rotas_entrega` |
| **Fidelidade** | `config_fidelidade`, `pontos_cliente`, `resgates_fidelidade` |
| **Segurança** | `alertas_seguranca`, `auditoria` |
| **Feedback** | `feedback_pedido` |

---

## 6. Kiosk Mode - Segurança

| Ação do Cliente | Detecção | Resposta |
|-----------------|----------|----------|
| Botão Voltar (1x) | `onBackPressed()` | Mensagem educativa |
| Botão Voltar (2x) | Contador | Alerta garçom |
| Botão Home/Recentes | `onUserLeaveHint()` | Retorno automático 1s + alerta |
| 3+ tentativas em 2min | Timer | Bloqueio + alerta gerente |

**Implementação:** Device Owner API + AdminReceiver + SystemAlertWindow

---

## 7. Tasks de Implementação

### Fase 1: Infraestrutura (P0)

- [ ] **1.1** Setup projeto Android (Gradle, módulos)
  → Verificar: `./gradlew build` sem erros

- [ ] **1.2** Configurar Hilt DI
  → Verificar: `@HiltAndroidApp` compila

- [ ] **1.3** Criar schema PostgreSQL (23 tabelas)
  → Verificar: Script executa sem erros no psql

- [ ] **1.4** Configurar MQTT Broker (Mosquitto)
  → Verificar: `mosquitto_pub/sub` conecta

- [ ] **1.5** Criar Room database + Entities para sync
  → Verificar: DAOs compilam, migrations funcionam

### Fase 2: Core Backend (P0)

- [ ] **2.1** API Ktor: Endpoints CRUD para todas entidades
  → Verificar: Postman/curl testa endpoints

- [ ] **2.2** Autenticação JWT com 6 perfis
  → Verificar: Token válido retorna dados corretos

- [ ] **2.3** Sync Engine: Room ↔ PostgreSQL
  → Verificar: Dados propagam entre tablet e servidor

- [ ] **2.4** MQTT handlers para notificações real-time
  → Verificar: Eventos chegam em < 100ms

### Fase 3: Kiosk Mode (P1)

- [ ] **3.1** DeviceOwner setup + AdminReceiver
  → Verificar: `dpm set-device-owner` funciona

- [ ] **3.2** Lock task mode (trava app)
  → Verificar: Não sai do app com botões hardware

- [ ] **3.3** Detector de tentativas de fuga
  → Verificar: Log de alertas aparece no sistema

- [ ] **3.4** Alertas MQTT para garçom/gerente
  → Verificar: Notificação chega no tablet do garçom

### Fase 4: UI/UX - Tablet Mesa (P2)

- [ ] **4.1** Tela de boas-vindas + input nome
- [ ] **4.2** Menu principal (Cardápio, Pedidos, Garçom, Conta)
- [ ] **4.3** Cardápio visual com variações
- [ ] **4.4** Carrinho + resumo do pedido
- [ ] **4.5** Status pedido em tempo real
- [ ] **4.6** Tela de divisão de conta
- [ ] **4.7** Feedback pós-pagamento

### Fase 5: UI/UX - Outros Perfis (P2)

- [ ] **5.1** Tablet Cozinha: Filas + Timers
- [ ] **5.2** Tablet Garçom: Mapa mesas + Alertas
- [ ] **5.3** Tablet Caixa: Pagamentos + Split
- [ ] **5.4** Tablet Gerente: Reservas + Dashboard
- [ ] **5.5** Tablet Admin: Gestão completa

### Fase 6: Integrações (P3)

- [ ] **6.1** Firebase backup quando online
- [ ] **6.2** Impressora térmica ESC/POS
- [ ] **6.3** (Futuro) iFood webhook
- [ ] **6.4** (Futuro) Pix/Mercado Pago

### Fase X: Verificação Final

- [ ] Lint: `./gradlew lint` sem erros críticos
- [ ] Tests: `./gradlew test` passa
- [ ] Build: `./gradlew assembleDebug` sucesso
- [ ] Security: `python .agent/skills/vulnerability-scanner/scripts/security_scan.py .`
- [ ] Kiosk Test: Tablet não sai do app com botões hardware
- [ ] MQTT Test: Latência < 100ms confirmada

---

## 8. Estrutura de Diretórios

```
menupro/
├── app/                          # App Android principal
│   ├── src/main/
│   │   ├── java/com/menupro/
│   │   │   ├── di/               # Hilt modules
│   │   │   ├── data/
│   │   │   │   ├── local/        # Room (entities, DAOs)
│   │   │   │   ├── remote/       # Ktor client, API
│   │   │   │   ├── sync/         # Sync engine
│   │   │   │   └── mqtt/         # MQTT handlers
│   │   │   ├── domain/           # Use cases, repositories
│   │   │   ├── ui/
│   │   │   │   ├── mesa/         # Telas cliente mesa
│   │   │   │   ├── cozinha/      # Telas cozinha
│   │   │   │   ├── garcom/       # Telas garçom
│   │   │   │   ├── caixa/        # Telas caixa
│   │   │   │   ├── gerente/      # Telas gerente
│   │   │   │   └── admin/        # Telas admin
│   │   │   ├── kiosk/            # Device owner, lock
│   │   │   └── util/             # Extensions, helpers
│   │   └── res/
│   └── build.gradle.kts
├── server/                       # Ktor API server
│   ├── src/main/kotlin/
│   │   ├── routes/
│   │   ├── models/
│   │   ├── database/
│   │   └── mqtt/
│   └── build.gradle.kts
├── database/                     # Scripts SQL
│   └── schema.sql
├── build.gradle.kts
└── settings.gradle.kts
```

---

## 9. Verificação

### Testes Automatizados
```bash
# Unit tests (ViewModels, UseCases)
./gradlew test

# Instrumented tests (Room, Compose UI)
./gradlew connectedAndroidTest

# Lint
./gradlew lint
```

### Testes Manuais
1. **Kiosk Mode:** Instalar app, ativar device owner, tentar sair → deve bloquear
2. **MQTT:** Fazer pedido no tablet mesa → aparecer na cozinha em < 1s
3. **Sync:** Desconectar WiFi → fazer pedidos → reconectar → sync automático
4. **Split pagamento:** 3 clientes na mesa → cada um paga sua parte

---

## 10. Done When

- [ ] App Android compila sem erros
- [ ] PostgreSQL com 23 tabelas funcionando
- [ ] MQTT conectando tablets ao servidor
- [ ] Kiosk mode bloqueia saída do app
- [ ] Pedido flui: Mesa → Cozinha → Garçom → Caixa
- [ ] Alertas de segurança chegam no tablet do garçom
