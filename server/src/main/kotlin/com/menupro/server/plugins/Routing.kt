package com.menupro.server.plugins

import com.menupro.server.routes.authRoutes
import com.menupro.server.routes.caixaRoutes
import com.menupro.server.routes.cozinhaRoutes
import com.menupro.server.routes.mesasExtrasRoutes
import com.menupro.server.routes.mesasRoutes
import com.menupro.server.routes.pedidosRoutes
import com.menupro.server.routes.produtosRoutes
import com.menupro.server.routes.usuariosRoutes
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

        // Realtime WebSocket (/ws)
        realtimeRoutes()

        // API Routes
        authRoutes()        // Auth (login, me, logout, users)
        usuariosRoutes()    // CRUD Usuarios (JWT + admin/gerente)
        mesasRoutes()       // CRUD Mesas (JWT)
        mesasExtrasRoutes() // Pedir conta / Chamar garçom (JWT + WS)
        produtosRoutes()    // Produtos e Categorias (JWT)
        pedidosRoutes()     // Pedidos (JWT + recálculo + WS)
        cozinhaRoutes()     // Cozinha (JWT + fila/status + WS)
        caixaRoutes()       // Caixa (JWT + pagamento + WS)
    }
}
