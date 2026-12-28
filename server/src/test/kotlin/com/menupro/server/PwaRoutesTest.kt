package com.menupro.server

import com.menupro.server.plugins.configureCORS
import com.menupro.server.plugins.configureForwardedHeaders
import com.menupro.server.plugins.configureSecurityHeaders
import com.menupro.server.routes.pwaRoutes
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PwaRoutesTest {

    @Test
    fun `app redirects to trailing slash and serves html manifest and sw with no-cache`() = testApplication {
        application {
            configureSecurityHeaders()
            routing {
                pwaRoutes()
            }
        }

        val noFollowClient = createClient {
            followRedirects = false
        }

        val redirectResp = noFollowClient.get("/app")
        assertEquals(HttpStatusCode.Found, redirectResp.status)
        assertEquals("/app/", redirectResp.headers[HttpHeaders.Location])

        val indexResp = client.get("/app/")
        assertEquals(HttpStatusCode.OK, indexResp.status)
        assertContains(indexResp.headers[HttpHeaders.ContentType].orEmpty(), "text/html")
        assertContains(indexResp.headers[HttpHeaders.CacheControl].orEmpty(), "no-cache")
        val html = indexResp.bodyAsText()
        assertContains(html, "manifest.json")
        assertContains(html, "apple-mobile-web-app-capable")

        val manifestResp = client.get("/app/manifest.json")
        assertEquals(HttpStatusCode.OK, manifestResp.status)
        assertContains(manifestResp.headers[HttpHeaders.ContentType].orEmpty(), "manifest+json")
        val manifestObj = Json.parseToJsonElement(manifestResp.bodyAsText()).jsonObject
        assertEquals("/app/", manifestObj["start_url"]?.jsonPrimitive?.content)

        val swResp = client.get("/app/sw.js")
        assertEquals(HttpStatusCode.OK, swResp.status)
        assertContains(swResp.headers[HttpHeaders.ContentType].orEmpty(), "javascript")
        assertContains(swResp.headers[HttpHeaders.CacheControl].orEmpty(), "no-cache")
    }

    @Test
    fun `static css js modules and icons are served with valid content types`() = testApplication {
        application {
            configureSecurityHeaders()
            routing {
                pwaRoutes()
            }
        }

        val assets = listOf(
            "/app/css/app.css" to "text/css",
            "/app/js/app.js" to "javascript",
            "/app/js/api.js" to "javascript",
            "/app/js/i18n.js" to "javascript",
            "/app/js/offline-outbox.js" to "javascript",
            "/app/js/views/courier.js" to "javascript",
            "/app/js/views/kitchen.js" to "javascript",
            "/app/js/views/network.js" to "javascript",
            "/app/js/views/reports.js" to "javascript",
            "/app/icons/icon.svg" to "svg",
            "/app/icons/icon-180.png" to "image/png",
            "/app/icons/icon-192.png" to "image/png",
            "/app/icons/icon-512.png" to "image/png"
        )

        for ((path, expectedType) in assets) {
            val resp = client.get(path)
            assertEquals(HttpStatusCode.OK, resp.status, "Expected 200 for $path")
            val actualCt = resp.headers[HttpHeaders.ContentType].orEmpty().lowercase()
            assertTrue(
                actualCt.contains(expectedType),
                "Unexpected Content-Type '$actualCt' for $path (expected to contain '$expectedType')"
            )
            val bytes = resp.readBytes()
            assertTrue(bytes.isNotEmpty(), "Expected non-empty body for $path")
            if (path.endsWith(".png")) {
                assertEquals(0x89.toByte(), bytes[0], "PNG magic byte mismatch for $path")
                assertEquals('P'.code.toByte(), bytes[1], "PNG magic byte mismatch for $path")
                assertEquals('N'.code.toByte(), bytes[2], "PNG magic byte mismatch for $path")
                assertEquals('G'.code.toByte(), bytes[3], "PNG magic byte mismatch for $path")
            }
        }
    }

    @Test
    fun `same-origin HTTPS module script behind reverse proxy succeeds while cross-origin is blocked`() = testApplication {
        application {
            configureForwardedHeaders(forceTrustProxy = true)
            configureSecurityHeaders()
            configureCORS(
                appEnvOverride = "production",
                rawHostsOverride = "",
                renderHostOverride = ""
            )
            routing {
                pwaRoutes()
            }
        }

        val sameOriginResp = client.get("/app/js/app.js") {
            header(HttpHeaders.Host, "mesadigital-pro-api.onrender.com")
            header(HttpHeaders.XForwardedProto, "https")
            header(HttpHeaders.Origin, "https://mesadigital-pro-api.onrender.com")
        }
        assertEquals(HttpStatusCode.OK, sameOriginResp.status)

        val crossOriginResp = client.get("/app/js/app.js") {
            header(HttpHeaders.Host, "mesadigital-pro-api.onrender.com")
            header(HttpHeaders.XForwardedProto, "https")
            header(HttpHeaders.Origin, "https://evil.example.com")
        }
        assertEquals(HttpStatusCode.Forbidden, crossOriginResp.status)
    }

    @Test
    fun `render external hostname is allowed over HTTPS in production while unknown origins stay blocked`() = testApplication {
        application {
            configureSecurityHeaders()
            configureCORS(
                appEnvOverride = "production",
                rawHostsOverride = "",
                renderHostOverride = "mesadigital-pro-api.onrender.com"
            )
            routing {
                pwaRoutes()
            }
        }

        val renderOriginResp = client.get("/app/js/app.js") {
            header(HttpHeaders.Origin, "https://mesadigital-pro-api.onrender.com")
        }
        assertEquals(HttpStatusCode.OK, renderOriginResp.status)

        val crossOriginResp = client.get("/app/js/app.js") {
            header(HttpHeaders.Origin, "https://evil.example.com")
        }
        assertEquals(HttpStatusCode.Forbidden, crossOriginResp.status)
    }
}
