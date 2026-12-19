# MesaDigital Pro — Controle de Tarefas (TASK.md)

Documento vivo com todas as decisões combinadas e o progresso das 6 etapas do projeto.

---

## Decisões Combinadas

- **Banco de Dados:** PostgreSQL na nuvem via **Supabase** (`Session Pooler`, porta `5432`, IPv4), usando o schema de 23 tabelas em `database/schema.sql` e dados iniciais em `database/seed.sql`.
- **Tempo Real:** **WebSockets nativos do Ktor** (`/ws` autenticado com JWT) em vez de MQTT/Mosquitto.
- **Testes no Linux (sem Android Studio):** Emulador CLI ultra-leve `mesadigital_tablet_lite` (Android 13 AOSP puro, `1280×800 @ 160dpi`, teclado físico ativado, `GPU_MODE=swiftshader_indirect`).
- **Escopo Final:** Escopo completo da spec original (6 perfis, Kiosk real em tablet, variações/adicionais, divisão de conta, impressora ESC/POS, reservas, delivery, fidelidade e nuvem), entregue em 6 etapas validadas.
- **Contas demo (senha padrão `admin123`):** `admin@restaurante.com`, `gerente@restaurante.com`, `cozinha@restaurante.com`, `garcom@restaurante.com`, `caixa@restaurante.com`, `mesa@restaurante.com`.

---

## Etapa 1 — Ambiente Linux CLI + Supabase + Build Base ✅

- [x] Corrigir `CREATE TYPE status_pagamento` duplicado em `database/schema.sql` (`status_pagamento_transacao` para tabela `pagamentos`).
- [x] Adicionar `'conta_pedida'` ao enum `status_mesa` em `database/schema.sql`.
- [x] Centralizar seed em `database/seed.sql` com os 6 perfis e `configuracoes_sistema`.
- [x] Configurar `server/.env` apontando para o Supabase Session Pooler (`aws-1-eu-west-2.pooler.supabase.com:5432`).
- [x] Instalar JDK 17 + Android Command-Line Tools + `platform-tools` + Android 35 + emulador CLI em `~/Android/Sdk`.
- [x] Criar AVD leve `mesadigital_tablet_lite` (Android 13 AOSP `1280×800`) e script `scripts/start-emulator.sh`.
- [x] Fixar `GPU_MODE=swiftshader_indirect` como padrão em `scripts/start-emulator.sh` (correção de crash Mesa DRI3 no MacBook Intel).
- [x] Gerar `./gradlew` Linux na raiz (Gradle 8.13) e `server/gradlew` (Gradle 8.5).
- [x] Fazer `app/build.gradle.kts` ler `API_BASE_URL` de `local.properties` e `ApiClient.kt` usar `BuildConfig.API_BASE_URL`.
- [x] Adicionar permissões `FOREGROUND_SERVICE_DATA_SYNC` e `POST_NOTIFICATIONS` no `AndroidManifest.xml`.
- [x] Validar conexão real do servidor Ktor com Supabase (`GET /health`, `GET /api/categorias` e login no emulador).

---

## Etapa 2 — Backend Seguro, `ENUM`s Corrigidos, WebSockets & Preview no Admin ✅

### Banco & Exposed ORM
- [x] Criar `PgColumnTypes.kt` (`PGEnum` e `PGJsonb`) para mapear tipos PostgreSQL corretamente no Exposed.
- [x] Atualizar `Tables.kt` e `UsuariosTable.kt` usando `pgEnum`/`pgJsonb`, colunas `hora_entregue`/`motivo_cancelamento` e timestamps dinâmicos (`CurrentTimestamp`).
- [x] Tornar `DatabaseFactory.dbQuery` não-bloqueante (`newSuspendedTransaction(Dispatchers.IO)`) e expor `loadEnv()`.
- [x] Remover senha hardcoded de `RunMigration.kt` e excluir script solto `server/run_migration.kt`.
- [x] Substituir hash inválido de `admin123` em `database/seed.sql` por hash BCrypt `$2a$10$` real verificado.

### Segurança, RBAC & Bugs de API
- [x] Remover backdoor público `GET /api/auth/reset-passwords` em `AuthRoutes.kt`.
- [x] Ler `JWT_SECRET` do `.env`/ambiente, corrigir null-safety no `validate` e adicionar helper `requireRoles` em `Authentication.kt`.
- [x] Unificar mensagem de erro no login e corrigir `POST /api/auth/users` (validação de perfil + insert tipado).
- [x] Proteger `/api/usuarios` com JWT (`admin`/`gerente`) e eliminar SQL Injection (substituir SQL bruto por Exposed parametrizado).
- [x] Proteger `/api/produtos` e `/api/categorias` (`GET` autenticado; escrita `admin`/`gerente`; soft-delete em produtos).
- [x] Proteger `/api/mesas` e `/api/mesas/{id}/pedir-conta`, adicionar `POST /api/mesas/{id}/chamar-garcom` e eliminar SQL bruto.
- [x] Proteger `/api/pedidos`: recálculo de preços no servidor, eliminar SQL bruto e `ApiResponse<Any>`, filtros em SQL antes do `limit` e queries em lote (sem N+1).
- [x] Proteger `/api/cozinha` (`cheff`/`garcom`/`gerente`/`admin`): filtros em SQL e batch de itens.
- [x] Proteger `/api/caixa` (`caixa`/`gerente`/`admin`): filtros em SQL, validação de `formaPagamento`, atualização de `pago_em` e liberação automática da mesa quando quitada.

### Tempo Real (WebSockets Nativos do Ktor)
- [x] Adicionar dependência `ktor-server-websockets` em `server/build.gradle.kts`.
- [x] Criar `WebSockets.kt` com `RealtimeHub` e rota autenticada `/ws` (header `Authorization` ou query `?token=`).
- [x] Disparar eventos `order_created`, `order_status_updated`, `table_status_updated`, `bill_requested`, `waiter_call` e `payment_registered` nas rotas.

### App Android — Preview Operacional no Admin & Correções Imediatas
- [x] Adicionar cards **Mesa (Cliente)** (com barra "Modo Pré-visualização • Voltar ao Admin") e **Gerente** no `AdminScreen.kt` + `NavHost.kt`.
- [x] Adicionar botão voltar opcional em `ManagerScreen.kt` quando aberto pelo Admin.
- [x] Corrigir scroll/teclado (`imePadding` + `verticalScroll`) em `LoginScreen.kt` para tablets paisagem.
- [x] Corrigir contraste (`Color.Black` sobre fundo escuro) nos diálogos CRUD do Admin, unificar `Theme.kt` em tema escuro completo (`surfaceContainerHigh = #252525` para todos os popups) e ocultar senha no cadastro de usuário (`PasswordVisualTransformation`).

### Validação da Etapa 2
- [x] Compilar servidor (`server/gradlew compileKotlin`) sem erros.
- [x] Testar contra o Supabase real: `404` no `/reset-passwords`, `401` sem token, `403` por perfil, login real, escrita em todos os `ENUM`s (`POST /api/pedidos` com preço recalculado, cozinha `em_preparo`→`pronto`→`entregue`, `pedir-conta`, pagamento `pix` liberando mesa) e handshake WebSocket `/ws`.
- [x] Compilar APK debug (`./gradlew assembleDebug`) sem erros.

---

## Etapa 3 — Fluxo Ponta a Ponta no App + WebSocket Client + Room Offline ✅

- [x] Criar cliente WebSocket Android (`ktor-client-okhttp` + `ktor-client-websockets`, `RealtimeClient.kt`) com reconexão automática e Kotlin `Flow` (removendo código morto de MQTT/Paho).
- [x] Corrigir passagem de nome e seletor de mesa da `WelcomeScreen` para `CartViewModel` (inclusive no modo pré-visualização do Admin).
- [x] Corrigir `CartScreen`/`MenuRepository` (enviar `taxaServico`, `observacoes`, `variacoes`, exibir erros) e conectar `MyOrdersScreen` à API + WebSocket.
- [x] Ligar **Chamar Garçom** (`POST /api/mesas/{id}/chamar-garcom`) e **Pedir Conta** (`POST /api/mesas/{id}/pedir-conta`) reais na `MenuScreen`.
- [x] Completar `WaiterViewModel` (cliente, pedidos ativos, chamadas de garçom, pedidos de conta e alertas Kiosk via WebSocket com banner dispensável) e botão voltar no fluxo de pedido do garçom.
- [x] Conectar KPIs reais no `ManagerScreen` (`Pedidos Hoje`, `Mesas Ocupadas`, `Faturamento`) via `ManagerViewModel` com atualização em tempo real.
- [x] Corrigir `KitchenScreen` (WebSocket ao vivo, timers atualizando a cada 30s, erros visíveis, filtro `PARA_LEVAR`) e `CashierScreen` (WebSocket ao vivo e aguardar resposta da API no diálogo de pagamento).
- [x] Corrigir race condition de logout e restringir bloqueio de `onBackPressed` apenas ao modo Mesa/Kiosk (`OnBackPressedDispatcher`).
- [x] Ativar DAOs do Room (`MenuDao`, `CategoriaEntity`, banco v2) para cache offline real do cardápio (removido fallback de 6 produtos falsos).
- [x] Remover exibição de credenciais demo da UI em build release (`BuildConfig.DEBUG`) e desativar `LogLevel.BODY` em release.
- [x] Compilar APK debug (`./gradlew assembleDebug`) com sucesso após migração OkHttp + WebSockets + Room v2.
- [x] Filtrar **Meus Pedidos** da Mesa para exibir apenas pedidos em aberto (`apenas_abertos=true`, forçado no servidor para `cliente_mesa`), mantendo histórico completo no Admin.

---

## Etapa 4 — Mesa & Caixa Avançados ✅

- [x] API + UI de variações e adicionais de produtos (`variacoes`, `opcoes_variacao`, CRUD no Admin em `ProductVariationsDialog`, personalização na Mesa em `ProductCustomizationDialog`, exibição no Carrinho e na Cozinha, validação obrigatória e recálculo real no servidor).
- [x] Divisão de conta (split) e registro de múltiplos pagamentos na tabela `pagamentos` (`SplitBillDialog` na Mesa por pessoas ou itens, pagamentos parciais e saldo restante em `CashierScreen`/`CaixaRoutes`, liberação automática da mesa somente quando quitada).
- [x] Descontos com permissão (`PATCH /api/caixa/pedidos/{id}/desconto`, limite do perfil `caixa` via `configuracoes_sistema.permite_desconto_maximo_percentual`) e pool de gorjetas (`gorjetas`, pré-preenchida em `10%` com botão **"Hoje não"** no Caixa, `TipsPoolDialog` e distribuição no Caixa/Gerente).
- [x] Feedback pós-pagamento (`feedback_pedido`, pop-up automático 1–5 estrelas na Mesa ao quitar via WebSocket com botão **"Agora não"**, KPI e `FeedbackSummaryDialog` no Gerente).
- [x] Correção do fluxo **Pedir Conta / Liberar Mesa**: removido botão "Fechar Conta" da `MenuScreen` (substituído por **Ver Carrinho**), movidos **Dividir Conta** e **Pedir Conta** para `MyOrdersScreen` apenas quando houver pedido aberto, validação `400` no servidor (`POST /api/mesas/{id}/pedir-conta` sem pedidos abertos) e botão **Liberar Mesa** no Admin (`TablesManagementScreen`) e Garçom (`WaiterScreen`).
- [x] Correção de serialização no servidor (`encodeDefaults = true` em `Serialization.kt`), `server/gradlew compileKotlin`, `./gradlew assembleDebug` e 17/17 testes ao vivo contra o Supabase (`test_etapa4.py` — Mesa 2 presa em `conta_pedida` sem pedidos foi liberada).
- [x] Ajustes de UX pós-teste: rótulo **"Meus Pedidos / Conta"** na `MenuScreen` quando há pedidos abertos, botão **"Avaliar"** manual em `MyOrdersScreen`, `PaymentDialog` em **2 colunas lado a lado** com campo/stepper **"Dividir por quantas pessoas / partes"** (`1..20`) e formas de pagamento sempre visíveis sem rolar, e tela dedicada `FeedbackManagementScreen` acessível pelo card **Avaliações** no Admin e no Gerente.

---

## Etapa 5 — Hardware & Operação Completa

- [ ] Endurecimento do Modo Kiosk para tablet real (Device Owner, restrições `UserManager`, `setTableInfo`, alertas de fuga em tempo real, PIN de saída para equipe).
- [ ] Impressora térmica ESC/POS (rede TCP / Bluetooth) para cozinha e comprovante de caixa.
- [ ] Módulo de Reservas (`reservas`).
- [ ] Módulo de Delivery (`entregadores`, `rotas_entrega`).
- [ ] Programa de Fidelidade (`config_fidelidade`, `pontos_cliente`, `resgates_fidelidade`).

---

## Etapa 6 — Nuvem, Relatórios, Testes & Release

- [ ] Upload de fotos reais de produtos via **Supabase Storage** (e estratégia de backup na nuvem).
- [ ] Telas reais de **Relatórios** e **Configurações** no Admin (`configuracoes_sistema`).
- [ ] Testes automatizados (Ktor server + ViewModels Android).
- [ ] Regras ProGuard (`kotlinx.serialization`), limpeza de warnings Material 3 e build Release (`assembleRelease`).
