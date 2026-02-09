# MesaDigital Pro - Task Tracking

## Fase 1: Infraestrutura (P0) ✅
- [x] Setup projeto Android (Gradle, módulos)
- [x] Configurar Hilt DI
- [x] Criar Room database + Entities
- [x] Configurar GitHub (Commit & Push)
- [ ] Criar schema PostgreSQL completo
- [ ] Configurar MQTT Broker

## Fase 2: Core Backend (P0) 🚧
- [x] API Ktor endpoints (Produtos, Categorias, Pedidos)
- [ ] Autenticação JWT (6 perfis)
- [ ] Sync Engine Room ↔ PostgreSQL
- [ ] MQTT handlers real-time

## Fase 3: UI/UX - Tablet Mesa (P1) 🚧
- [x] Tela boas-vindas + input nome
- [x] Menu principal (cardápio visual com Coil)
- [x] Carrinho de compras (envio para API)
- [x] Tela "Meus Pedidos" (status do pedido)
- [x] Funcionalidade "Chamar Garçom"
- [ ] Variações/adicionais
- [ ] Status pedido real-time (MQTT)
- [ ] Divisão de conta

## Fase 4: Kiosk Mode (P2)
- [ ] DeviceOwner + AdminReceiver
- [ ] Lock task mode
- [ ] Detector tentativas de fuga
- [ ] Alertas MQTT para garçom

## Fase 5: Outros Perfis (P3)
- [ ] Tablet Cozinha
- [ ] Tablet Garçom  
- [ ] Tablet Caixa
- [ ] Tablet Gerente

## Fase 6: Integrações & Verificação
- [ ] Firebase backup
- [ ] Impressora ESC/POS
- [ ] Lint check & Unit tests
- [ ] Build release
