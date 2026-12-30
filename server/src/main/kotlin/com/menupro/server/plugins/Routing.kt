package com.menupro.server.plugins

import com.menupro.server.routes.authRoutes
import com.menupro.server.routes.caixaRoutes
import com.menupro.server.routes.cargosRoutes
import com.menupro.server.routes.configuracoesRoutes
import com.menupro.server.routes.cozinhaRoutes
import com.menupro.server.routes.deliveryRoutes
import com.menupro.server.routes.estoqueRoutes
import com.menupro.server.routes.expedientesRoutes
import com.menupro.server.routes.feedbackRoutes
import com.menupro.server.routes.fidelidadeRoutes
import com.menupro.server.routes.gorjetasRoutes
import com.menupro.server.routes.hospitalityRoutes
import com.menupro.server.routes.mesasExtrasRoutes
import com.menupro.server.routes.mesasRoutes
import com.menupro.server.routes.networkOwnerRoutes
import com.menupro.server.routes.pedidosRoutes
import com.menupro.server.routes.produtosRoutes
import com.menupro.server.routes.pwaRoutes
import com.menupro.server.routes.relatoriosRoutes
import com.menupro.server.routes.reservasRoutes
import com.menupro.server.routes.segurancaRoutes
import com.menupro.server.routes.superAdminRoutes
import com.menupro.server.routes.usuariosRoutes
import com.menupro.server.routes.variacoesRoutes
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Application.configureRouting() {
    routing {
        // Health check
        get("/") {
            call.respondText("MesaDigital Server is running!")
        }

        get("/health") {
            call.respond(mapOf("status" to "ok", "version" to "1.0.0"))
        }

        // Surgical Mobile & KDS PWA (/app/)
        pwaRoutes()

        // Realtime WebSocket (/ws)
        realtimeRoutes()

        // API Routes
        authRoutes()        // Auth (login, me, logout, users)
        cargosRoutes()      // Cadastro de Cargos / Roles (admin CRUD, gerente read)
        usuariosRoutes()    // CRUD Usuarios (JWT + admin/gerente)
        mesasRoutes()       // CRUD Mesas (JWT)
        mesasExtrasRoutes() // Pedir conta / Chamar garçom (JWT + WS)
        produtosRoutes()    // Produtos e Categorias (JWT)
        variacoesRoutes()   // Variações e Opções de Produto (JWT + admin/gerente escrita)
        pedidosRoutes()     // Pedidos (JWT + recálculo + variações + WS)
        cozinhaRoutes()     // Cozinha (JWT + fila/status + WS)
        caixaRoutes()       // Caixa (JWT + split pagamento + desconto + gorjetas + WS)
        gorjetasRoutes()    // Pool de gorjetas (JWT + distribuição)
        feedbackRoutes()    // Feedback pós-pagamento (JWT + resumo gerente/admin)
        expedientesRoutes() // Fechamento de dia / turno e alertas de pendência
        segurancaRoutes()   // Alertas Kiosk + saída híbrida (PIN equipe / Gerente)
        reservasRoutes()    // Módulo de Reservas (garcom/caixa/gerente/admin)
        deliveryRoutes()    // Módulo de Delivery e Entregadores (caixa/gerente/admin)
        configuracoesRoutes() // Configurações regionais / idioma / moeda / fuso por loja
        relatoriosRoutes()    // Relatórios gerenciais completos (admin/gerente)
        fidelidadeRoutes()    // Programa de Fidelidade (cartão anônimo / telefone / e-mail)
        superAdminRoutes()    // Painel Super-Admin Multi-Tenant (organizações, lojas, módulos)
        networkOwnerRoutes()  // Painel do Dono de Rede Multi-Filial (dashboard consolidado + troca de filial)
        estoqueRoutes()       // Módulo Estoque, IA Vision, Recebimento com Validade & Purchase Orders
        hospitalityRoutes()   // Módulo Hospitality & Catering B2B (portal público, orçamentos, execução & cozinha)
    }
}
