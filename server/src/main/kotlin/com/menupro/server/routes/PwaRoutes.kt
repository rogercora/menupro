package com.menupro.server.routes

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.http.content.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

private const val NO_CACHE_HEADER = "no-cache, no-store, must-revalidate"

private suspend fun ApplicationCall.respondPwaResource(
    resourcePath: String,
    contentType: ContentType,
    noCache: Boolean = false
) {
    val stream = Thread.currentThread().contextClassLoader.getResourceAsStream(resourcePath)
        ?: return respond(HttpStatusCode.NotFound, "PWA resource not found: $resourcePath")

    val bytes = stream.use { it.readBytes() }
    if (noCache) {
        response.headers.append(HttpHeaders.CacheControl, NO_CACHE_HEADER)
    }
    respondBytes(bytes = bytes, contentType = contentType, status = HttpStatusCode.OK)
}

fun Route.pwaRoutes() {
    get("/app") {
        call.respondRedirect("/app/", permanent = false)
    }

    get("/app/") {
        call.respondPwaResource(
            resourcePath = "pwa/index.html",
            contentType = ContentType.Text.Html.withCharset(Charsets.UTF_8),
            noCache = true
        )
    }

    get("/app/index.html") {
        call.respondPwaResource(
            resourcePath = "pwa/index.html",
            contentType = ContentType.Text.Html.withCharset(Charsets.UTF_8),
            noCache = true
        )
    }

    get("/app/manifest.json") {
        call.respondPwaResource(
            resourcePath = "pwa/manifest.json",
            contentType = ContentType("application", "manifest+json").withCharset(Charsets.UTF_8),
            noCache = true
        )
    }

    get("/app/sw.js") {
        call.respondPwaResource(
            resourcePath = "pwa/sw.js",
            contentType = ContentType.Application.JavaScript.withCharset(Charsets.UTF_8),
            noCache = true
        )
    }

    staticResources("/app", "pwa")
}

