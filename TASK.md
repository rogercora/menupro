# MesaDigital Pro — Controle de Tarefas (TASK.md)

Documento vivo com todas as decisões combinadas e o progresso das 7 etapas do projeto.

---

## Decisões Combinadas

- **Banco de Dados:** PostgreSQL na nuvem via **Supabase** (`Session Pooler`, porta `5432`, IPv4), usando o schema de 23 tabelas em `database/schema.sql` e dados iniciais em `database/seed.sql`.
- **Tempo Real:** **WebSockets nativos do Ktor** (`/ws` autenticado com JWT) em vez de MQTT/Mosquitto.
- **Testes no Linux (sem Android Studio):** Emulador CLI ultra-leve `mesadigital_tablet_lite` (Android 13 AOSP puro, `1280×800 @ 160dpi`, teclado físico ativado, `GPU_MODE=swiftshader_indirect`).
- **Escopo Final:** Escopo completo da spec original (7 perfis, Kiosk real em tablet, variações/adicionais, divisão de conta, impressora ESC/POS, reservas, delivery, fidelidade e nuvem), entregue em 7 etapas validadas.
- **Contas demo — Loja Brasil (`PT-BR` / `R$` / `America/Sao_Paulo`, senha padrão `admin123`):** `admin@restaurante.com`, `gerente@restaurante.com`, `cozinha@restaurante.com`, `garcom@restaurante.com`, `caixa@restaurante.com`, `mesa@restaurante.com`, `entregador@restaurante.com`.
- **Contas demo — Loja UK `London Met` (`en-GB` / `£` / `Europe/London`, sem produtos pré-cadastrados, senha padrão `admin123`):** `admin@londonmet.co.uk`, `manager@londonmet.co.uk`, `kitchen@londonmet.co.uk`, `waiter@londonmet.co.uk`, `cashier@londonmet.co.uk`, `table@londonmet.co.uk`, `courier@londonmet.co.uk`.
- **Convenção Britânica (`en-GB`):** `Caixa` deve aparecer sempre como **`Till`** (nunca `Cashier`) em toda a interface e recibos.
- **Arquitetura SaaS Dual-Mode (mesmo repositório):** em vez de duplicar projetos no GitHub, cada loja terá futuramente um `modo_operacao` em Configurações (`mesa_pos_pago` para **Table Service / Pay Later** — Brasil e dine-in UK — vs. `totem_pre_pago` para **Self-Order Kiosk / Pay First** — cafeterias UK e fast-food). Ao fechar o marco atual de mesa pós-pago, criaremos a tag/release **`v1.0-table-service`** no GitHub.
- **Visão Global (pós-lançamento):** Preparar o produto na Etapa 7 para venda internacional com multi-idioma (PT-BR / EN), fuso horário dinâmico por loja e suporte multi-moeda.

---

## Próxima Sessão (Ao Retornar)

- [x] **1. Auditoria de Pedidos Cancelados (`Pedidos (Admin)` + `Relatórios`):** devolver `motivoCancelamento`, `canceladoPorNome`, `canceladoPorPerfil` e `canceladoEm` em `GET /api/pedidos` (`PedidosRoutes.kt` + `DTOs.kt`) e em `GET /api/relatorios/completo` (`RelatoriosRoutes.kt`, usando o fuso da loja), exibir o quadro vermelho de cancelamento no card/modal de `OrdersManagementScreen.kt` e a seção **Pedidos Cancelados / Cancelled Orders** em `ReportsScreen.kt` (bilíngue PT-BR/EN-GB + rolagem), e recompilar `app-debug.apk`.
- [x] **2. Concluir teste no Galaxy Tab S10 Ultra (Wi-Fi):** validar `curl http://localhost:8080/health` no MacBook, liberar porta `8080` no firewall (`sudo ufw allow 8080/tcp`) se necessário e conectar o tablet em `http://192.168.1.83:8080` (ou `./scripts/start-tunnel.sh`).
- [x] **3. Etapa 6A — Blindagem de Segurança SaaS:** RLS ativo nas 26 tabelas do Supabase, `JWT_SECRET` estrito (fail-fast ≥ 32 chars), JWT curto (30 min) + `sessoes_refresh` com rotação e revogação imediata (logout/desativação), rate limit no login (`429`), política de senha forte, CORS restrito + headers de segurança, WebSocket sem `?token=` (header `Authorization` / `?ticket=` uso único), `sslmode=require` + tuning HikariCP, Android Keystore AES-256-GCM, `allowBackup=false`, `network_security_config.xml` HTTPS-only no Release (HTTP liberado só em Debug), regras ProGuard R8, testes unitários + 7 checks E2E ao vivo (porta `8081`) + `assembleDebug` e `assembleRelease` verdes.
- [x] **4. Etapa 6B (Custo Zero):** upload real de fotos comprimidas (**WebP máx. 600×600 px** ~25–50 KB via `ImageCompressor.kt`, galeria/câmera em `ProductsManagementScreen.kt` → **Supabase Storage** bucket `produtos` com auto-criação, validação de magic bytes e exclusão da foto antiga) + `server/Dockerfile`, `server/.dockerignore` e `render.yaml` prontos para deploy gratuito no **Render Free** (suporte a `PORT` e 512 MB RAM).
- [x] **5. Parte 1A — Painel Super-Admin Multi-Tenant + Base de Organizações/Redes + Feature Flags de Módulos:** tabela `organizacoes` + `lojas.organizacao_id` (base para Dono de Rede), perfil `super_admin` (`superadmin@mesadigital.pro`), 10 módulos ligáveis/desligáveis (`mesas`, `cozinha`, `delivery`, `reservas`, `fidelidade`, `gorjetas`, `kiosk`, `relatorios`, `avaliacoes`, `impressora`) com bloqueio real no backend (`403`) e ocultação em tempo real na UI Android, 3 presets (*Restaurante Completo*, *Cafeteria / Totem*, *Delivery Express*), suspensão/reativação imediata e reset de senha do Admin com auditoria.
- [x] **6. Parte 1B — Painel do Dono de Rede Multi-Filial:** novo perfil `admin_rede`, `usuarios.organizacao_id`, `sessoes_refresh.perfil_sessao`, criação/edição do Dono da Rede pelo Super-Admin, dashboard consolidado (`GET /api/rede/overview?periodo=hoje|7d|30d`) com moedas estritamente separadas (`£` só UK / `R$` só BR, nunca somadas entre si), troca instantânea de filial sem logout (`POST /api/rede/selecionar-loja/{id}` + `POST /api/rede/voltar-rede`) e botão **`← Rede / ← Network`** no topo do Admin.
- [x] **7. Item 2 (PWA Web leve `/app/`) + Acesso 4G/5G HTTPS na Nuvem (Render Free — £0):** publicado em `https://mesadigital-pro-api.onrender.com/app` (região `frankfurt`, `XForwardedHeaders` + CORS HTTPS validados no iPhone real).
- [x] **8. Parte 3A — Offline-First do Entregador (Backend + PWA + Android):** idempotência em `/cheguei` e `/entregar`, cache local + Outbox no PWA (`offline-outbox.js`) e Room v3 + WorkManager no Android.
- [x] **9. Parte 3B — Polish Material 3 + Release Assinado (£0):** warnings `AutoMirrored` / `MenuAnchorType` / `HorizontalDivider` limpos, assinatura local segura (`scripts/generate-release-keystore.sh`, `keystore.properties` + `mesadigital-release.jks` em `.gitignore` e `chmod 600`), URL padrão do Release fixada em `https://mesadigital-pro-api.onrender.com`, **`app-release.apk`** e **`app-release.aab`** assinados e verificados (Play Store opcional para depois).
- [x] **10. Trava Regional de Idioma & Moeda (BR vs UK):** Login detecta o idioma do aparelho/navegador sem botão `PT / EN` (Android + PWA); país (`BR`/`UK`), idioma e moeda definidos exclusivamente pelo **Super-Admin** em Redes (`organizacoes.pais` com migração automática) e Lojas (bloqueio `403` em `PUT /api/configuracoes` e bloqueio de misturar filiais BR/UK na mesma rede); `admin_rede` e `admin`/`gerente` sem botão de troca de idioma (Android + PWA `sw.js v3`); **UK** 100% travado em Inglês/`£` (sem PIX e sem seletor no cliente); **BR** mostra botão discreto `🇧🇷 PT | 🇬🇧 EN` apenas no tablet do cliente (`WelcomeScreen` e `MenuScreen`), mantendo preços sempre em **`R$`** e resetando ao iniciar novo pedido no Totem.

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

### Endurecimento Operacional (Pós-Etapa 4) ✅
- [x] **Cardápio & Meus Pedidos:** removido ícone de carrinho duplicado no topo direito de `MenuScreen`; adicionado botão **"Pagar Conta"** no topo direito (visível apenas quando `openOrderCount > 0`, abrindo resumo com **Pedir Conta** e **Dividir Conta**); adicionado `navigationBarsPadding()` em `MyOrdersScreen`.
- [x] **Integridade de Mesa & Alerta de Evasão/Pendência:** `PATCH /api/mesas/{id}/status` bloqueia liberação normal (`400`) com pedidos não pagos; `GET /api/pedidos` com `apenas_abertos=true` retorna `[]` para mesas `livre`; `WaiterViewModel` conta pedidos não pagos (mesmo após `entregue`); novo endpoint `POST /api/mesas/{id}/liberar-com-pendencia` desvincula pedidos com tag `[PENDENCIA_EVASAO|Ex-Mesa X]`, grava em `auditoria` e dispara alerta WebSocket `unpaid_walkout_alert`; destaque vermelho **`SEM PAGAMENTO • Ex-Mesa X`** no Caixa (com **"Dar Baixa (Perda)"** restrito a `gerente`/`admin` com motivo obrigatório) e banner vermelho clicável no Gerente e Admin.
- [x] **Virada de Dia & Fechamento de Expediente:** nova tabela `expedientes` (em `database/schema.sql` e auto-criada idempotentemente em `DatabaseFactory.init()`), endpoints `GET /api/expediente/atual` e `POST /api/expediente/encerrar` (com `409` se houver pendências sem confirmação explícita, registro em `auditoria` e evento WS `day_closed`); KPIs **"Pedidos Hoje"** e **"Faturamento"** filtrados pelo expediente atual (fuso `America/Sao_Paulo`), mantendo contas em aberto/evasões visíveis entre dias; `CloseDayDialog` com botão **"Encerrar Dia"** no Gerente e no Admin.
- [x] **Sessão Expirada (`401`):** `HttpResponseValidator` global no `ApiClient` emitindo `sessionExpired` → redirecionamento automático ao Login com mensagem *"Sessão expirada. Faça login novamente."* e correção de propagação de erro em `TablesManagementScreen`/`UsersManagementScreen`.
- [x] **Verificação ao vivo:** `server/gradlew compileKotlin` OK, `./gradlew assembleDebug` OK, 14/14 verificações ao vivo contra o Supabase (`8081` encerrado após o teste) — Pedido `#3` da Mesa 1 desvinculado como `SEM PAGAMENTO • Ex-Mesa 1` para aparecer no Caixa/Gerente/Admin sem sumir.

---

## Etapa 5 — Hardware & Operação Completa

### Parte 5A — Segurança Kiosk & Impressora Térmica ESC/POS ✅
- [x] Endurecimento do Modo Kiosk para tablet real (Device Owner, restrições `UserManager`, `LOCK_TASK_FEATURE_NONE`, `setTableInfo`, persistência em `alertas_seguranca` + alertas em tempo real via WebSocket, saída híbrida por **5 toques** no cabeçalho da Mesa: **PIN da equipe** 4–6 dígitos com hash BCrypt + bloqueio 60s após 3 erros + alerta crítico + fallback **Gerente/Admin**, auditoria e tela `KioskSecurityScreen` no Admin/Gerente).
- [x] Impressora térmica ESC/POS (`EscPosBuilder`, `PrinterPreferences`, `ThermalPrinterManager` TCP/IP porta `9100` e Bluetooth SPP com permissões Android 12+, `PrintPreviewDialog` fiel ao papel 58mm/80mm, tela `PrinterSettingsScreen` no Admin/Gerente, botões de impressão na Cozinha e no Caixa, e teste unitário com socket TCP loopback real `EscPosBuilderTest`).
- [x] **Transações & 2ª Via de Recibo:** endpoint `GET /api/caixa/transacoes` (acesso completo para `caixa`, `gerente` e `admin` — filtros `hoje`, `7d`, `30d`, `mes_anterior`, `todos`, forma de pagamento e busca por pedido/mesa/cliente), tela `TransactionsScreen` acessível no Caixa, Admin e Gerente, com botão **2ª Via** (`RECIBO DE PAGAMENTO (2a VIA)` + operador do caixa).
- [x] **Gestão de Gorjetas (Admin & Gerente):** endpoints `GET /api/gorjetas/relatorio`, `PUT /api/gorjetas/config`, `PUT /api/gorjetas/participantes` (lista fixa salva em `configuracoes_sistema.integracoes_json["gorjeta_participantes_ids"]` e sincronizada com `GET`/`POST`/`PUT /api/usuarios` via `recebeGorjeta`) e `POST /api/gorjetas/distribuir` evoluído (rateio automático 1-clique pela equipe fixa ou edição manual auditada); tela `TipsManagementScreen` com abas **Equipe & Ganhos** (switches **Recebe / Não recebe** + valor recebido e previsto), **Por Dia** (**`Distribuir Agora`** em 1 toque) e **Entradas** + switch **`Gorjeta`** no cadastro/edição de **Usuários**.
- [x] Ajustes de UX pós-teste: botão **`Limpar`** branco no Carrinho, recibo apenas após pagamento (**`Imprimir Recibo`** largo em `Pagos Hoje`), ícone da impressora ampliado na Cozinha (`40dp`), pré-visualização limpa sem termos técnicos (`Papel 80mm` / `Fechar` ou `Imprimir Agora`).

### Parte 5B — Módulos Operacionais (em partes)
- [x] **5B-1 — Módulo de Reservas (`reservas`):** backend completo (`GET`/`POST`/`PUT`/`PATCH status` com trava de conflito ±90 min, check-in automático ocupando mesa, cancelamento/conclusão liberando mesa ociosa e auditoria) + tela `ReservationsScreen` acessível no **Admin**, **Gerente**, **Garçom** e **Caixa**.
- [x] **5B-2 — Módulo de Delivery (`entregadores`, `rotas_entrega`, `clientes_delivery`):** backend completo (`DeliveryRoutes.kt` com CRUD de entregadores, criação de pedido delivery com recálculo real e entrada na Cozinha, **pagamento na entrega** — maquininha Crédito/Débito, PIX, Dinheiro com troco automático —, preparo para apps via `origem` e `entregaExterna`, despacho, conclusão/acerto gerando pagamento em `Transações` e etiqueta ESC/POS) + **Novo Pedido Delivery em Tela Cheia 2 passos** (busca instantânea sem acentos e abas de categorias para 1.000+ itens, grade virtualizada `LazyVerticalGrid`, variações/adicionais e observações por item, endereço estruturado com `CEP`/`Rua`/`Número`/`Bairro`/`Complemento`/`Ponto de Referência`, cadastro e autopreenchimento por telefone via `clientes_delivery`, correção de ordenação fixa de produtos e total `R$ 0,00` quando vazio) + **trava de fluxo Cozinha → Delivery → Entregador** (`Pendente → Em Preparo → Pronto → Em Entrega → Entregue` validada no servidor e na UI, seleção obrigatória de entregador ativo para entrega própria, filtro por entregador e aba `Prontos`, rastreabilidade de equipe `Atendente / Cozinha / Entregador / cancelado_por` e alerta em tempo real `delivery_ready_for_pickup` quando a Cozinha finaliza) + tela `DeliveryScreen` no **Admin**, **Gerente** e **Caixa**.
- [x] **5B-2B — Modo Entregador Mobile, Fila da Vez (FIFO), Lote & Testes em 4G/5G (custo zero):**
  - [x] Novo perfil `entregador` no banco (`perfil_usuario`), colunas `usuario_id`, `disponivel_desde` e `max_pedidos_simultaneos` (padrão `3`) em `entregadores`, migração idempotente em `DatabaseFactory.init()` + conta demo `entregador@restaurante.com` / `admin123`, e auto-vínculo ao criar/editar usuário `entregador`.
  - [x] **Fila Justa da Vez (FIFO) 1-para-1:** entregadores online sem entregas ativas e sem acertos pendentes ordenados por `disponivel_desde ASC` (`#1 da fila`, `#2`, etc.), pareamento **1-para-1** dos pedidos prontos (`#1` recebe o 1º pronto, `#2` o 2º; bloqueio de auto-empilhamento pelo entregador; agrupamento exclusivo da equipe) e retorno automático ao final da fila ao concluir tudo.
  - [x] **Despacho em Lote (Multi-pedidos):** seleção de vários pedidos prontos no Delivery (`Checkbox "Juntar"` integrado ao botão `Despachar` e dentro do modal + barra **`Despachar Juntos`** → `POST /api/delivery/rotas/despachar-lote`) com validação de capacidade (`maxPedidosSimultaneos`), bloqueio com acerto pendente e registro em `auditoria`.
  - [x] **Acerto Seguro no Caixa (Opção A):** pedidos *Pagar na Entrega* confirmados pelo entregador entram em `retornando` (**`Aguardando Acerto no Caixa`**) com alerta em tempo real `delivery_settlement_pending`; o Caixa/Gerente/Admin dá o OK via **`Confirmar Acerto`** (filtro **`Acerto Caixa`**), gravando em `pagamentos` e liberando o entregador de volta à fila FIFO.
  - [x] **Tela Mobile `CourierMobileScreen` + Pré-visualização em Formato de Celular:** card **`Entregador (Celular)`** na seção **Operacional** do Admin exibindo moldura centralizada de celular (`412dp`) no tablet com seletor rápido de entregadores; visão limpa exibindo **apenas os próprios pedidos** do entregador, ações em 1 toque (**Google Maps / Waze**, **WhatsApp** pré-preenchido *"Cheguei na porta"*, **Ligar**), banner grande de cobrança/maquininha/troco, toggle Online/Pausa e etapas `Cheguei na Porta` → `Entregue`.
  - [x] Script `scripts/start-tunnel.sh` pronto (`cloudflared`) para testes reais no celular via **4G/5G sem custo de nuvem**.
- [x] **5B-3 — Programa de Fidelidade (`config_fidelidade`, `pontos_cliente`, `resgates_fidelidade`):** regras livres pelo Admin/Gerente (**Por Valor Gasto** ou **Cartão-Selo por Pedido** + recompensas customizáveis + validade e limite opcional), privacidade total GDPR/LGPD com **Cartão Anônimo `FID-XXXX`** (gerado em 1 clique sem exigir telefone/e-mail e impresso no recibo térmico ESC/POS junto com pontos ganhos e saldo), busca unificada por código/telefone/e-mail/nome, resgate como desconto direto no **Till** (`PaymentDialog`), auto-acúmulo no **Delivery** para clientes já inscritos, tela `LoyaltyManagementScreen` (3 abas: **Regras & Prêmios**, **Clientes**, **Resgates**) no **Admin** e **Gerente**, e auditoria completa. *(Fecha 100% da Etapa 5!)*

---

## Etapa 6 — Nuvem, Relatórios, Distribuição & Release

- [x] **Modo Offline-First para o Entregador (Parte 3A):** endpoints idempotentes `/cheguei` e `/entregar` (`X-Idempotency-Key` + `occurredAt` seguro ±24h/60s, sem duplicação nem erro `409` em retry), cache local + Outbox no **PWA iPhone/Web** (`offline-outbox.js`, `sw.js` v2, banner offline/pendente, auto-sync ao voltar sinal) e **Android** (Room v3 `courier_dashboard_cache` + `courier_outbox`, `WorkManager` `CourierOutboxSyncWorker` em background, `ConnectivityManager` em primeiro plano). `Retirar Pedido` e `Online/Pausa` continuam exigindo internet para proteger a Fila FIFO. *(Testes unitários no servidor e Android.)*
- [x] **Blindagem de Segurança SaaS (Security Hardening — Etapa 6A):**
  - [x] Ativar **RLS (Row Level Security)** em todas as 26 tabelas do Supabase (`database/rls_security.sql` + idempotente em `DatabaseFactory.init()`) bloqueando acesso direto via API pública (`anon`/`authenticated`) sem afetar a conexão direta do Ktor.
  - [x] Remover fallback fixo de `JWT_SECRET` em `Authentication.kt` (fail-fast na inicialização se ausente, `< 32` chars ou placeholder).
  - [x] Release Android seguro: **HTTPS/WSS obrigatório** (`usesCleartextTraffic="false"` + `network_security_config.xml` no Release; HTTP liberado apenas em `app/src/debug/res/xml/network_security_config.xml`), `allowBackup="false"` e criptografia do token JWT/refresh via **Android Keystore** (`TokenCrypto.kt` AES-256-GCM).
  - [x] **Rate Limiting** no `/api/auth/login` (`429` + `Retry-After`) + política de senha forte (mín. 8 chars, letra e número) na criação de usuários (`validatePasswordStrength` + UI).
  - [x] **CORS restrito** via `CORS_ALLOWED_HOSTS`/`APP_ENV` + headers (`X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`) + autenticação WebSocket sem token na URL (header `Authorization: Bearer` ou ticket efêmero de uso único `POST /api/auth/ws-ticket`).
  - [x] **JWT curto (30 min) + Refresh Token revogável** (`sessoes_refresh`, rotação atômica, auto-refresh silencioso no `ApiClient`/`RealtimeClient`, revogação imediata no logout e ao desativar usuário via `SessionSecurityGuard`).
  - [x] `sslmode=require` automático + tuning HikariCP (`maxLifetime=300s`, `keepaliveTime=120s`), **testes unitários (`SecurityUtilsTest`) e 7 checks ao vivo incluindo isolamento Multi-Tenant** (Brasil × `London Met`), `assembleDebug` e `assembleRelease` (R8 + ProGuard `kotlinx.serialization`) aprovados.
- [x] Docker + Blueprint gratuito do servidor Ktor prontos (`server/Dockerfile`, `server/.dockerignore`, `render.yaml` para **Render Free** 512 MB RAM + leitura de `PORT` em `Application.kt` + guia em `server/README.md`) — custo £0 quando decidir subir 24h na nuvem.
- [x] **Acesso 4G/5G HTTPS na Nuvem (Deploy Render Free — £0):** publicado via Blueprint (`render.yaml`, região `frankfurt`, commits `54fb788` e `eeecc1b` com `XForwardedHeaders` + `RENDER_EXTERNAL_HOSTNAME`) em **`https://mesadigital-pro-api.onrender.com`** (`/app` validado no Safari do iPhone real em HTTPS, funcionando em Wi-Fi e 4G/5G sem depender do notebook ligado).
- [x] Upload de fotos reais de produtos via **Supabase Storage** (`SupabaseStorageService.kt`, `POST /api/produtos/upload-imagem`, bucket público `produtos` criado automaticamente, limite `512 KB`, magic bytes, exclusão automática da foto antiga apenas no namespace da própria loja, compressão Android `ImageCompressor.kt` para **WebP máx. 600×600 px** ~25–50 KB com seletor Galeria/Câmera em `ProductsManagementScreen.kt`).
- [x] Tela real de **Relatórios (`Reports`)** no **Admin** e **Gerente** (RBAC estrito `admin`/`gerente` via `GET /api/relatorios/completo`, 100% bilíngue `PT-BR`/`EN-GB`, moeda dinâmica `R$`/`£`, fuso dinâmico por loja, filtros `hoje`/`7d`/`30d`/`mes_anterior`/`todos`, 4 abas: **Resumo**, **Produtos**, **Equipe** e **Operação** — cobrindo Mesa, Para Levar e Delivery — e impressão térmica ESC/POS **Relatório X/Z** com teste unitário) — *(Configurações já concluída na 7A)*.
- [ ] Testes automatizados (Ktor server + ViewModels Android).
- [x] Regras ProGuard (`kotlinx.serialization`), limpeza de warnings Material 3 (`AutoMirrored` / `MenuAnchorType` / `HorizontalDivider`) e build Release assinado (`app-release.apk` + `app-release.aab` via `keystore.properties` local gitignored, URL padrão `https://mesadigital-pro-api.onrender.com`, custo £0).
- [x] **PWA Web Leve (`/app/` — Mobile & KDS para iPhone/iPad, £0):** servida diretamente pelo próprio servidor Ktor em `server/src/main/resources/pwa/` (`PwaRoutes.kt`, estática e pronta para Vercel depois). Inclui `manifest.json`, `sw.js`, ícones PNG/SVG (`180/192/512`), safe-area iOS, dica de instalação no Safari, tema dark (zero roxo), 100% bilíngue (`PT-BR` / `EN-GB`, `£`/`R$` separados, `Till`), login com auto-refresh deduplicado, WebSocket via ticket (`POST /api/auth/ws-ticket`), **Entregador Mobile** (fila da vez, Maps/Waze/WhatsApp/Ligar, banner de cobrança localizado, `Cheguei` → `Entregue`, acerto no Till), **Cozinha KDS** (3 colunas no iPad/TV, filtros no iPhone, timers ao vivo, som opcional, proteção para pedidos `delivery`), **Dono de Rede** (KPIs separados por moeda + `Gerenciar Filial →` + `← Rede`) e **Relatórios Gerenciais** (Resumo, Produtos, Equipe/Op., Cancelados). *(Validado no iPhone real via HTTPS em `https://mesadigital-pro-api.onrender.com/app`.)*
- [ ] Publicação oficial na **Google Play Store** (`.aab` assinado) e deploy opcional da pasta PWA na Vercel.

---

## Etapa 7 — SaaS Multi-Tenant, Internacionalização (i18n) & Venda Global

- [x] **7A — Loja `London Met` Multi-Tenant + Configurações Regionais + `EN-GB` & `£` (Core & Admin):**
  - [x] 2ª loja independente **`London Met`** criada idempotentemente em `DatabaseFactory.init()` (fuso `Europe/London`, moeda `GBP £`, idioma `en-GB`, métodos sem `PIX`, 8 mesas `LM-TABLE-1..8` e 7 contas demo `admin/manager/kitchen/waiter/cashier/table/courier@londonmet.co.uk` / `admin123`) — **zero produtos/categorias** para o usuário cadastrar o cardápio real em inglês; loja brasileira intacta.
  - [x] API `GET/PUT /api/configuracoes` (`ConfiguracoesRoutes.kt`) persistindo região, idioma, moeda, fuso, rodapé de recibo, gorjeta padrão, desconto máximo e métodos de pagamento (merge seguro em `integracoes_json`, auditoria e broadcast WS `settings_updated`).
  - [x] Fuso horário dinâmico por loja (`loadStoreZone(lojaUuid)`) aplicado em `ExpedientesRoutes`, `CaixaRoutes`, `GorjetasRoutes`, `ReservasRoutes`, `DeliveryRoutes` e `SegurancaRoutes`.
  - [x] Motor reativo de idioma/moeda no Android (`AppLocaleManager` + `LocalAppLocale`), seletor rápido `PT | EN` + **Endereço do Servidor** no Login (para conectar **Galaxy Tab S10 Ultra** em LAN/túnel sem recompilar o APK), nova tela **`SettingsScreen`** e tradução `PT-BR / EN-GB` + moeda `R$ / £` de **Login**, **Admin**, **Configurações**, **Categorias**, **Produtos & Variações**, **Gerente / Fechamento do Dia**, **Navegação / Pedido Enviado** e **Recibos ESC/POS** (com teste unitário UK).
- [x] **7B — Tradução `EN-GB` & `£` de 100% das telas operacionais restantes + `Caixa` → `Till`:** Mesa/Cardápio/Carrinho/Meus Pedidos/Split Bill/Avaliação, Cozinha, Garçom/Chamar Garçom, Till (`Cashier` renomeado globalmente para **`Till`**)/Transações/Pool de Gorjetas, Reservas, Delivery/Entregador (com `Postcode`, `Flat / Unit`, template WhatsApp UK e `Pending Till Settlement`), Mesas/Usuários/Pedidos/Avaliações/Gorjetas/Segurança Kiosk/Impressora/Pré-visualização e ocultação automática de `PIX` fora do modo Brasil.
- [x] **Modo Totem / Balcão Pré-Pago (`totem_pre_pago` — Self-Order Kiosk / Pay First) + Tag `v1.0-table-service`:** chavinha de `modo_operacao` em `configuracoes_sistema.integracoes_json["operacao"]` mantendo um único repositório (`mesa_pos_pago` vs. `totem_pre_pago`). Tag **`v1.0-table-service`** publicada no GitHub (`07369af`). No modo Totem, o cliente escolhe **Comer Aqui (`Eat In` — mesa/placa obrigatória)** ou **Para Levar (`Takeaway`)**, monta o pedido sem taxa de serviço, informa cartão fidelidade opcional (`FID-XXXX`), e escolhe **Pagar Agora no Totem** (`Demo Contactless` pronto para demo; `SumUp`, `Stripe Terminal` e `Dojo` estruturados para chave do terminal) **ou** **Pagar no Caixa / Till (Dinheiro)** — onde o pedido fica bloqueado fora da Cozinha (`[TOTEM_AGUARDANDO_PAGAMENTO]`) até o operador quitar no Till, liberando automaticamente no KDS e exibindo a **Senha `#42`** (com ticket térmico ESC/POS bilíngue e teste unitário).
- [x] **Painel Super-Admin Multi-Tenant (SaaS — Parte 1A):** tabela `organizacoes` + `lojas.organizacao_id` (base estrutural para redes/franquias), novo perfil `super_admin` (`superadmin@mesadigital.pro`, isolado das rotas de loja e blindado contra suspensão da loja 1), `SuperAdminRoutes.kt` (`GET /api/superadmin/overview`, CRUD de Organizações/Redes e Lojas, suspensão/reativação com revogação imediata de sessões e reset de senha do Admin com auditoria), **Feature Flags / Módulos (`modulos_ativos` via `ModuleGuard.kt`)** aplicando `403` no servidor e ocultando cards/atalhos em tempo real na UI Android (`AdminScreen`, `ManagerScreen`, `CashierScreen`, `WaiterScreen`), 3 presets (*Restaurante Completo*, *Cafeteria / Totem*, *Delivery Express*) e tela bilíngue `SuperAdminScreen.kt`.
- [x] **Painel do Dono de Rede Multi-Filial (SaaS — Parte 1B):** novo perfil `admin_rede` (`usuarios.organizacao_id` + `sessoes_refresh.perfil_sessao`), gestão do Dono da Rede dentro da aba *Redes* no Super-Admin (`POST /api/superadmin/organizacoes/{id}/dono`), API `NetworkOwnerRoutes.kt` (`GET /api/rede/overview?periodo=hoje|7d|30d`, `POST /api/rede/selecionar-loja/{lojaId}`, `POST /api/rede/voltar-rede`) com isolamento estrito por organização e separação automática de moedas (`GBP £` para UK e `BRL R$` para Brasil, nunca somadas entre si), tela bilíngue `NetworkOwnerScreen.kt` (KPIs + busca + cards por filial + `Gerenciar Filial →`), e botão **`← Rede` / `← Network`** em `AdminScreen.kt`. *(Testes unitários `NetworkOwnerTest`, 11/11 checks E2E ao vivo na porta `8081` com limpeza JDBC e `assembleDebug` verdes.)*
- [ ] Clonar/copiar cardápio de uma filial para outra dentro da mesma Rede (deixado para etapa futura).
- [ ] Mensagens da API e erros localizáveis (códigos de erro ou suporte a `Accept-Language` no servidor Ktor).
- [ ] Integração oficial de Marketplaces via Webhooks / Hub Agregador (iFood no Brasil; Deliveroo, Uber Eats e Just Eat no UK/Europa via Deliverect/Otter), aproveitando os campos `origem` e `entregaExterna` já preparados na 5B-2.
