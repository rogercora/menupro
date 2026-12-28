package com.menupro.server.plugins

import com.menupro.server.database.DatabaseFactory
import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Lojas
import com.menupro.server.database.tables.Organizacoes
import com.menupro.server.database.tables.Usuarios
import io.ktor.server.application.*
import io.ktor.server.plugins.*
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.selectAll
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private val secureRandom = SecureRandom()

fun sha256Hex(raw: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
    return buildString(digest.size * 2) {
        for (b in digest) {
            append(((b.toInt() ushr 4) and 0xF).toString(16))
            append((b.toInt() and 0xF).toString(16))
        }
    }
}

fun generateSecureTokenHex(bytes: Int = 32): String {
    val buffer = ByteArray(bytes)
    secureRandom.nextBytes(buffer)
    return buildString(buffer.size * 2) {
        for (b in buffer) {
            append(((b.toInt() ushr 4) and 0xF).toString(16))
            append((b.toInt() and 0xF).toString(16))
        }
    }
}

fun validatePasswordStrength(password: String): String? {
    if (password.length < 8) {
        return "A senha deve ter pelo menos 8 caracteres"
    }
    if (password.none { it.isLetter() }) {
        return "A senha deve conter pelo menos 1 letra"
    }
    if (password.none { it.isDigit() }) {
        return "A senha deve conter pelo menos 1 número"
    }
    return null
}

fun ApplicationCall.clientIpAddress(): String {
    val trustProxy = (System.getenv("TRUST_PROXY") ?: DatabaseFactory.loadEnv()["TRUST_PROXY"])
        ?.equals("true", ignoreCase = true) == true
    if (trustProxy) {
        val forwarded = request.headers["X-Forwarded-For"]
            ?.split(",")
            ?.firstOrNull()
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        if (forwarded != null) return forwarded
    }
    return request.origin.remoteHost.ifBlank { "unknown" }
}

object LoginRateLimiter {
    private data class AttemptBucket(
        val attempts: Int,
        val windowStartMs: Long
    )

    private val buckets = ConcurrentHashMap<String, AttemptBucket>()

    private fun maxAttempts(): Int =
        (System.getenv("LOGIN_RATE_LIMIT_MAX") ?: DatabaseFactory.loadEnv()["LOGIN_RATE_LIMIT_MAX"])
            ?.toIntOrNull()
            ?.coerceAtLeast(1)
            ?: 10

    private fun windowMs(): Long {
        val seconds = (System.getenv("LOGIN_RATE_LIMIT_WINDOW_SEC")
            ?: DatabaseFactory.loadEnv()["LOGIN_RATE_LIMIT_WINDOW_SEC"])
            ?.toLongOrNull()
            ?.coerceAtLeast(10L)
            ?: 300L
        return seconds * 1000L
    }

    private fun ipKey(ip: String): String = "ip:${ip.trim().lowercase()}"
    private fun pairKey(ip: String, email: String): String =
        "pair:${ip.trim().lowercase()}|${email.trim().lowercase()}"

    private fun checkKey(key: String, now: Long, limit: Int, window: Long): Long? {
        val bucket = buckets[key] ?: return null
        val elapsed = now - bucket.windowStartMs
        if (elapsed >= window) {
            buckets.remove(key, bucket)
            return null
        }
        return if (bucket.attempts >= limit) {
            ((window - elapsed) / 1000L).coerceAtLeast(1L)
        } else {
            null
        }
    }

    private fun incrementKey(key: String, now: Long, window: Long) {
        buckets.compute(key) { _, existing ->
            if (existing == null || now - existing.windowStartMs >= window) {
                AttemptBucket(attempts = 1, windowStartMs = now)
            } else {
                existing.copy(attempts = existing.attempts + 1)
            }
        }
    }

    private fun pruneIfNeeded(now: Long, window: Long) {
        if (buckets.size > 10_000) {
            buckets.entries.removeIf { now - it.value.windowStartMs >= window }
        }
    }

    fun checkRetryAfterSeconds(ip: String, email: String, nowMs: Long = System.currentTimeMillis()): Long? {
        val limit = maxAttempts()
        val window = windowMs()
        val byPair = checkKey(pairKey(ip, email), nowMs, limit, window)
        val byIp = checkKey(ipKey(ip), nowMs, limit * 3, window)
        return listOfNotNull(byPair, byIp).maxOrNull()
    }

    fun recordFailure(ip: String, email: String, nowMs: Long = System.currentTimeMillis()) {
        val window = windowMs()
        pruneIfNeeded(nowMs, window)
        incrementKey(pairKey(ip, email), nowMs, window)
        incrementKey(ipKey(ip), nowMs, window)
    }

    fun clearSuccess(ip: String, email: String) {
        buckets.remove(pairKey(ip, email))
    }

    fun resetForTests() {
        buckets.clear()
    }
}

data class WsTicketData(
    val userId: String,
    val lojaId: String,
    val perfil: String,
    val nome: String,
    val jti: String,
    val expiresAtMs: Long
)

object WsTicketStore {
    private const val TTL_MS = 30_000L
    private val tickets = ConcurrentHashMap<String, WsTicketData>()

    fun issue(
        userId: String,
        lojaId: String,
        perfil: String,
        nome: String,
        jti: String,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        pruneExpired(nowMs)
        val ticket = generateSecureTokenHex(32)
        tickets[ticket] = WsTicketData(
            userId = userId,
            lojaId = lojaId,
            perfil = perfil,
            nome = nome,
            jti = jti,
            expiresAtMs = nowMs + TTL_MS
        )
        return ticket
    }

    fun consume(ticket: String, nowMs: Long = System.currentTimeMillis()): WsTicketData? {
        val normalized = ticket.trim()
        if (normalized.isEmpty()) return null
        val data = tickets.remove(normalized) ?: return null
        if (nowMs > data.expiresAtMs) return null
        return data
    }

    private fun pruneExpired(nowMs: Long) {
        if (tickets.size > 1_000) {
            tickets.entries.removeIf { nowMs > it.value.expiresAtMs }
        }
    }

    fun resetForTests() {
        tickets.clear()
    }
}

object SessionSecurityGuard {
    private data class CachedUserState(
        val userId: UUID,
        val lojaId: UUID,
        val orgId: UUID?,
        val active: Boolean,
        val expiresAtMs: Long
    )

    private const val USER_CACHE_TTL_MS = 15_000L
    private val revokedJtis = ConcurrentHashMap<String, Long>()
    private val userActiveCache = ConcurrentHashMap<String, CachedUserState>()

    fun revokeJti(jti: String, expiresAtMs: Long) {
        if (jti.isBlank()) return
        val now = System.currentTimeMillis()
        if (revokedJtis.size > 5_000) {
            revokedJtis.entries.removeIf { now > it.value }
        }
        revokedJtis[jti] = expiresAtMs
    }

    fun isJtiRevoked(jti: String): Boolean {
        if (jti.isBlank()) return false
        val expiresAt = revokedJtis[jti] ?: return false
        if (System.currentTimeMillis() > expiresAt) {
            revokedJtis.remove(jti, expiresAt)
            return false
        }
        return true
    }

    fun invalidateUser(userId: UUID) {
        userActiveCache.entries.removeIf { it.value.userId == userId }
    }

    fun invalidateStore(lojaId: UUID) {
        userActiveCache.entries.removeIf { it.value.lojaId == lojaId }
    }

    fun invalidateOrganization(orgId: UUID) {
        userActiveCache.entries.removeIf { it.value.orgId == orgId }
    }

    suspend fun isUserAndStoreActive(
        userId: UUID,
        lojaId: UUID,
        claimedPerfil: String? = null
    ): Boolean {
        val cacheKey = "$userId:$lojaId:${claimedPerfil.orEmpty()}"
        val now = System.currentTimeMillis()
        val cached = userActiveCache[cacheKey]
        if (cached != null && now < cached.expiresAtMs) {
            return cached.active
        }

        val (active, resolvedOrgId) = try {
            dbQuery {
                val userRow = Usuarios.selectAll()
                    .where { (Usuarios.id eq userId) and (Usuarios.ativo eq true) }
                    .singleOrNull() ?: return@dbQuery false to null

                val dbPerfil = userRow[Usuarios.perfil]
                val userOrgId = userRow[Usuarios.organizacaoId]

                when (dbPerfil) {
                    "super_admin" -> {
                        val ok = claimedPerfil == null || claimedPerfil == "super_admin"
                        ok to null
                    }
                    "admin_rede" -> {
                        if (userOrgId == null) return@dbQuery false to null
                        val orgActive = Organizacoes.selectAll()
                            .where { (Organizacoes.id eq userOrgId) and (Organizacoes.ativa eq true) }
                            .count() > 0
                        if (!orgActive) return@dbQuery false to userOrgId
                        val ok = when (claimedPerfil) {
                            null, "admin_rede" -> true
                            "admin" -> Lojas.selectAll()
                                .where {
                                    (Lojas.id eq lojaId) and
                                        (Lojas.organizacaoId eq userOrgId) and
                                        (Lojas.ativa eq true)
                                }
                                .count() > 0
                            else -> false
                        }
                        ok to userOrgId
                    }
                    else -> {
                        if (userRow[Usuarios.lojaId] != lojaId) return@dbQuery false to null
                        if (claimedPerfil != null && dbPerfil != claimedPerfil) return@dbQuery false to null
                        val storeActive = Lojas.selectAll()
                            .where { (Lojas.id eq lojaId) and (Lojas.ativa eq true) }
                            .count() > 0
                        storeActive to null
                    }
                }
            }
        } catch (_: Exception) {
            return false
        }

        if (userActiveCache.size > 5_000) {
            userActiveCache.entries.removeIf { now >= it.value.expiresAtMs }
        }
        userActiveCache[cacheKey] = CachedUserState(
            userId = userId,
            lojaId = lojaId,
            orgId = resolvedOrgId,
            active = active,
            expiresAtMs = now + USER_CACHE_TTL_MS
        )
        return active
    }
}

