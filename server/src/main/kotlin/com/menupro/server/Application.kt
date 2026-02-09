package com.menupro.server

import com.menupro.server.database.DatabaseFactory
import com.menupro.server.plugins.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*

fun main() {
    val port = System.getenv("SERVER_PORT")?.toIntOrNull() ?: 8080
    
    embeddedServer(Netty, port = port, host = "0.0.0.0") {
        module()
    }.start(wait = true)
}

fun Application.module() {
    // Initialize database
    DatabaseFactory.init()
    
    // Configure plugins
    configureSerialization()
    configureCORS()
    configureAuth()      // JWT Authentication
    configureRouting()
    
    log.info("MesaDigital Server started on port ${System.getenv("SERVER_PORT") ?: 8080}")
}

