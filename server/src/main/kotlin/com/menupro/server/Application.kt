package com.menupro.server

import com.menupro.server.database.DatabaseFactory
import com.menupro.server.plugins.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*

fun main() {
    val env = DatabaseFactory.loadEnv()
    val port = System.getenv("PORT")?.toIntOrNull()
        ?: System.getenv("SERVER_PORT")?.toIntOrNull()
        ?: env["SERVER_PORT"]?.toIntOrNull()
        ?: 8080

    embeddedServer(Netty, port = port, host = "0.0.0.0") {
        module()
    }.start(wait = true)
}

fun Application.module() {
    // Fail fast if JWT_SECRET is missing, too short, or a placeholder
    JWTConfig.validateConfig()

    // Initialize database
    DatabaseFactory.init()

    // Configure plugins
    configureSerialization()
    configureSecurityHeaders()
    configureForwardedHeaders()
    configureCORS()
    configureWebSockets()
    configureAuth()      // JWT Authentication
    configureRouting()

    val effectivePort = System.getenv("PORT")
        ?: System.getenv("SERVER_PORT")
        ?: DatabaseFactory.loadEnv()["SERVER_PORT"]
        ?: "8080"
    log.info("MesaDigital Server started on port $effectivePort")
}
