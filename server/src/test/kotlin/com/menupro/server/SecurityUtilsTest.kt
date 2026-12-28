package com.menupro.server

import com.menupro.server.plugins.LoginRateLimiter
import com.menupro.server.plugins.SessionSecurityGuard
import com.menupro.server.plugins.WsTicketStore
import com.menupro.server.plugins.sha256Hex
import com.menupro.server.plugins.validatePasswordStrength
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SecurityUtilsTest {

    @AfterTest
    fun tearDown() {
        LoginRateLimiter.resetForTests()
        WsTicketStore.resetForTests()
    }

    @Test
    fun `validatePasswordStrength enforces length letter and digit`() {
        assertNotNull(validatePasswordStrength("123456"))
        assertNotNull(validatePasswordStrength("abcdefgh"))
        assertNotNull(validatePasswordStrength("12345678"))
        assertNotNull(validatePasswordStrength("abc123"))
        assertNull(validatePasswordStrength("Cafe2026"))
        assertNull(validatePasswordStrength("MesaDigital9"))
    }

    @Test
    fun `LoginRateLimiter blocks on 11th failure and clears pair on success`() {
        val ip = "10.0.0.1"
        val email = "user@test.com"
        val baseTime = 1_000_000L

        repeat(10) { idx ->
            assertNull(LoginRateLimiter.checkRetryAfterSeconds(ip, email, baseTime + idx))
            LoginRateLimiter.recordFailure(ip, email, baseTime + idx)
        }

        val retryAfter = LoginRateLimiter.checkRetryAfterSeconds(ip, email, baseTime + 20)
        assertNotNull(retryAfter)
        assertTrue(retryAfter > 0)

        // Successful login clears pair bucket
        LoginRateLimiter.clearSuccess(ip, email)
        assertNull(LoginRateLimiter.checkRetryAfterSeconds(ip, email, baseTime + 25))
    }

    @Test
    fun `WsTicketStore issues single-use short-lived tickets`() {
        val now = 2_000_000L
        val ticket = WsTicketStore.issue(
            userId = "u1",
            lojaId = "l1",
            perfil = "admin",
            nome = "Admin",
            jti = "jti-1",
            nowMs = now
        )
        assertEquals(64, ticket.length)

        val consumed = WsTicketStore.consume(ticket, now + 1_000L)
        assertNotNull(consumed)
        assertEquals("u1", consumed.userId)
        assertEquals("l1", consumed.lojaId)

        // Second reuse must fail
        assertNull(WsTicketStore.consume(ticket, now + 2_000L))

        // Expired ticket must fail
        val expiredTicket = WsTicketStore.issue("u1", "l1", "admin", "Admin", "jti-2", nowMs = now)
        assertNull(WsTicketStore.consume(expiredTicket, now + 31_000L))
    }

    @Test
    fun `sha256Hex is deterministic and distinct`() {
        val h1 = sha256Hex("token-alpha")
        val h2 = sha256Hex("token-alpha")
        val h3 = sha256Hex("token-beta")
        assertEquals(64, h1.length)
        assertEquals(h1, h2)
        assertNotEquals(h1, h3)
    }

    @Test
    fun `SessionSecurityGuard tracks revoked JTIs`() {
        val jti = "test-jti-revoke"
        assertFalse(SessionSecurityGuard.isJtiRevoked(jti))
        SessionSecurityGuard.revokeJti(jti, System.currentTimeMillis() + 60_000L)
        assertTrue(SessionSecurityGuard.isJtiRevoked(jti))
    }
}

