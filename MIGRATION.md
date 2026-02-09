# MesaDigital Pro - Relatório de Migração
**Data:** 2026-02-08
**Frameworks:** Android (Jetpack Compose) + Servidor Ktor (Kotlin)
**Banco de Dados:** PostgreSQL

## 1. O que foi Implementado ✅

### Servidor Backend (`/server`)
*   **Tecnologia:** Ktor Server (Netty), Kotlin, Exposed ORM
*   **Banco de Dados:** PostgreSQL (`mesadigital`)
*   **Endpoints API:**
    *   `GET /api/categorias`: Lista todas as categorias
    *   `GET /api/produtos`: Lista produtos (com filtro `ativo=true`)
    *   `POST /api/pedidos`: Cria novo pedido com itens
*   **Configuração:** Arquivo `.env` para credenciais do banco.
*   **Seed:** Script SQL inicial (`database/seed.sql`) populado com categorias e produtos de teste.

### App Android (`/app`)
*   **Arquitetura:** MVVM + Clean Architecture simplificada
*   **UI:** Jetpack Compose (Material3)
*   **Injeção de Dependência:** Hilt (Dagger)
*   **Rede:** Ktor Client (ContentNegotiation, Logging)
*   **Imagens:** Coil (AsyncImage)
*   **Telas:**
    *   `WelcomeScreen`: Entrada do cliente e seleção de mesa
    *   `MenuScreen`: Cardápio visual com categorias laterais e grid de produtos
    *   `CartScreen`: Carrinho de compras com envio para API
    *   `MyOrdersScreen`: Histórico de pedidos com status
    *   `CallWaiterDialog`: Funcionalidade de chamar garçom
*   **Navegação:** Jetpack Navigation Compose

## 2. Desafios Atuais 🚧

*   **Performance:** Primeira requisição ao servidor pode ser lenta (Cold start). Implementar cache local (Room) ou pré-carregamento.
*   **Imagens:** Atualmente usando URLs do Unsplash. Necessário backend para upload de imagens reais dos produtos ou S3/CDN.
*   **Real-time:** O status do pedido na tela "Meus Pedidos" é estático. Necessário implementar WebSocket ou MQTT para atualização em tempo real (Cozinha -> Mesa).
*   **Autenticação:** O sistema atualmente é "aberto". Necessário implementar JWT para proteger rotas administrativas e diferenciar perfis (Garçom, Cozinha, Caixa).

## 3. Próximos Passos (TODO) 📋

1.  **Modo Kiosk (Prioridade P1):**
    *   Configurar `DeviceOwner` para travar o tablet no app.
    *   Implementar `AdminReceiver` e prevenção de saída.
2.  **App da Cozinha/Garçom (Prioridade P2):**
    *   Criar novo módulo ou variante build para tablets da equipe.
    *   Tela de "Pedidos Pendentes" para a cozinha (Kanban).
3.  **Integração com Hardware:**
    *   Impressão térmica (ESC/POS) ao enviar pedido.
4.  **Testes:**
    *   Cobrir ViewModels com Unit Tests.
    *   Testes de integração Ktor (Server).

## 4. Como Rodar em Outra IDE (IntelliJ IDEA / Android Studio)

### Pré-requisitos
*   JDK 17 configurado (`JAVA_HOME`)
*   PostgreSQL rodando na porta 5432
*   Android SDK configurado

### Passos
1.  **Clone o repo:** `git clone https://github.com/rogercora/menupro.git`
2.  **Banco de Dados:**
    *   Crie o banco `mesadigital` no PostgreSQL.
    *   Rode o script `database/schema.sql` (se existir) ou deixe o Exposed criar as tabelas.
    *   Rode o script `database/seed.sql` para popular dados.
3.  **Configurar Backend:**
    *   Abra a pasta `/server` como projeto.
    *   Crie o arquivo `.env` na raiz do server com:
        ```env
        DB_URL=jdbc:postgresql://localhost:5432/mesadigital?user=postgres&password=SUA_SENHA
        DB_USER=postgres
        DB_PASSWORD=SUA_SENHA
        ```
    *   Execute a classe `Application.kt`.
4.  **Configurar Android:**
    *   Abra a pasta raiz como projeto Android.
    *   Sincronize o Gradle.
    *   No arquivo `ApiClient.kt`, verifique o `BASE_URL`.
        *   Emulador: `http://10.0.2.2:8080`
        *   Dispositivo Físico: IP da sua máquina (ex: `http://192.168.1.5:8080`)
    *   Execute o app no emulador/dispositivo (`Shift+F10`).
