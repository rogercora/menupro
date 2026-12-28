package com.menupro.server.plugins

import com.menupro.server.database.DatabaseFactory
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.plugins.cors.routing.*

private val SecurityHeadersPlugin = createApplicationPlugin(name = "SecurityHeaders") {
    onCallRespond { call, _ ->
        call.response.headers.append("X-Content-Type-Options", "nosniff", safeOnly = false)
        call.response.headers.append("X-Frame-Options", "DENY", safeOnly = false)
        call.response.headers.append("Referrer-Policy", "no-referrer", safeOnly = false)
    }
}

fun Application.configureSecurityHeaders() {
    install(SecurityHeadersPlugin)
}

fun Application.configureCORS() {
    val env = DatabaseFactory.loadEnv()
    val appEnv = (System.getenv("APP_ENV") ?: env["APP_ENV"] ?: "development").trim().lowercase()
    val isProd = appEnv == "production"
    val rawHosts = (System.getenv("CORS_ALLOWED_HOSTS") ?: env["CORS_ALLOWED_HOSTS"] ?: "").trim()

    install(CORS) {
        allowMethod(HttpMethod.Options)
        allowMethod(HttpMethod.Get)
        allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Put)
        allowMethod(HttpMethod.Delete)
        allowMethod(HttpMethod.Patch)

        allowHeader(HttpHeaders.Authorization)
        allowHeader(HttpHeaders.ContentType)
        allowHeader(HttpHeaders.Accept)
        allowHeader("X-Requested-With")

        if (rawHosts.isNotEmpty()) {
            val hosts = rawHosts.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            if (!isProd && hosts.contains("*")) {
                anyHost()
            } else {
                for (entry in hosts) {
                    if (entry == "*") continue
                    val normalized = entry
                        .removePrefix("https://")
                        .removePrefix("http://")
                        .trimEnd('/')
                    allowHost(normalized, schemes = listOf("https", "http"))
                }
            }
        } else if (!isProd) {
            allowHost("localhost:3000", schemes = listOf("http", "https"))
            allowHost("localhost:5173", schemes = listOf("http", "https"))
            allowHost("localhost:8080", schemes = listOf("http", "https"))
            allowHost("127.0.0.1:3000", schemes = listOf("http", "https"))
            allowHost("127.0.0.1:8080", schemes = listOf("http", "https"))
        }
        // In production with empty CORS_ALLOWED_HOSTS, cross-origin browser requests are denied by default.
    }
}
