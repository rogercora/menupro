# Resumo do Projeto MesaDigital Pro - Parte 1

## 📅 Data: 08-09/02/2026

## 🎯 Objetivo Inicial
Criar uma plataforma de autoatendimento para mesas de restaurante usando tablets Android, com um backend robusto em Kotlin/Ktor.

## 🏗️ Fase 1: Configuração e Infraestrutura

### 1. Novo Projeto Android
- Criação do projeto `MesaDigital` com **Jetpack Compose** (Material3).
- Configuração do **Gradle** com libs essenciais:
  - Compose Foundation/UI
  - Hilt (Injeção de Dependência)
  - Room (Banco de dados local)
  - Ktor Client (Rede)
  - Coil (Carregamento de Imagens)
- Estrutura de pacotes organizada: `ui`, `data`, `network`, `di`, `repository`, `model`.

### 2. Servidor Backend (Ktor)
- Implementação de servidor Ktor com Netty.
- Integração com **PostgreSQL** usando **Exposed ORM**.
- Criação do banco de dados `mesadigital` e tabelas via Schema/Exposed.
- Configuração de variáveis de ambiente (`.env`) para segurança das credenciais.

### 3. Banco de Dados
- Criação de scripts SQL:
  - `database/schema.sql`: Definição das tabelas (Produtos, Categorias, Pedidos, ItensPedido, Mesas).
  - `database/seed.sql`: Dados iniciais para teste (4 categorias, 11 produtos, 5 mesas).

## 📱 Fase 2: Desenvolvimento do App Android (Tablet)

### 1. Navegação e Telas
- **WelcomeScreen:** Tela de boas-vindas onde o cliente digita seu nome para iniciar.
- **MenuScreen:** Cardápio digital visual grid de produtos e sidebar de categorias.
  - Carregamento de imagens via URL (Coil).
  - Botão "Chamar Garçom" (Dialog com motivos).
  - Botão "Meus Pedidos" com badge de status.
- **CartScreen:** Carrinho de compras.
  - Edição de quantidade.
  - Cálculo de subtotal + taxa de serviço (10%).
  - Envio do pedido para a API.
- **MyOrdersScreen:** Histórico de pedidos realizados na sessão atual.
  - Status visual (Aguardando, Preparando, Pronto).

### 2. Camada de Dados e Rede
- **ApiClient:** Cliente HTTP usando Ktor para comunicação com o backend.
- **Repository Pattern:** `MenuRepository` para abstrair chamadas de API.
- **ViewModels:**
  - `MenuViewModel`: Gerencia estado do cardápio e loading.
  - `CartViewModel`: Gerencia estado do carrinho e envio de pedidos.

## 🔗 Fase 3: Integração e Testes

### 1. Conexão App-Servidor
- Configuração de acesso à rede local (Cleartext Traffic).
- Testes no emulador Android (`10.0.2.2`) conectando ao localhost (`127.0.0.1`).
- Validação do fluxo completo: **Escolher Mesa -> Ver Cardápio -> Adicionar Item -> Enviar Pedido -> Ver no Histórico**.

### 2. Versionamento
- Inicialização do repositório Git.
- Criação de `.gitignore` adequado para Android/Kotlin.
- Push para GitHub: `https://github.com/rogercora/menupro.git`.

## 📄 Documentação Gerada

1.  **TASK.md:** Checklist detalhado do progresso do projeto.
2.  **MIGRATION.md:** Guia técnico para configurar o ambiente em outra máquina/IDE.
3.  **parte1.md:** Este resumo.

## 🚧 Próximos Passos (Planejados)

1.  **Modo Kiosk (Prioridade P1):** Travar o tablet no app para evitar uso indevido.
2.  **App da Equipe (P2):** Versões para Cozinha (Kanban de pedidos) e Garçom.
3.  **Real-time:** Implementar MQTT para notificações instantâneas (ex: "Pedido Pronto").
