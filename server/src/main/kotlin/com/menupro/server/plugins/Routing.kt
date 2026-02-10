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
        
        // API Routes
        authRoutes()      // Auth (login, logout)
        usuariosRoutes()  // CRUD Usuarios
        mesasRoutes()     // CRUD Mesas
        mesasExtrasRoutes() // Ações extras de mesa (pedir conta)
        produtosRoutes()  // Produtos e Categorias
        pedidosRoutes()   // Pedidos
        cozinhaRoutes()   // Cozinha (fila, status)
        caixaRoutes()     // Caixa (pagamentos)
    }
}
