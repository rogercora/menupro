package com.menupro.server.plugins

import com.menupro.server.database.DatabaseFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.UUID

object SupabaseStorageService {
    const val MAX_IMAGE_BYTES = 524_288 // 512 KB hard cap (compressed WebP kiosk photos are ~25-50 KB)

    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    @Volatile
    private var bucketReady = false

    private fun config(): Triple<String, String, String>? {
        val env = DatabaseFactory.loadEnv()
        val url = (System.getenv("SUPABASE_URL") ?: env["SUPABASE_URL"])
            ?.trim()
            ?.trimEnd('/')
            ?.takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
            ?: return null
        val secretKey = (System.getenv("SUPABASE_SECRET_KEY")
            ?: env["SUPABASE_SECRET_KEY"]
            ?: System.getenv("SUPABASE_SERVICE_ROLE_KEY")
            ?: env["SUPABASE_SERVICE_ROLE_KEY"])
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val bucket = (System.getenv("SUPABASE_STORAGE_BUCKET") ?: env["SUPABASE_STORAGE_BUCKET"])
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "produtos"
        return Triple(url, secretKey, bucket)
    }

    /**
     * Validates real image magic bytes, MIME type, and maximum payload size.
     * Returns the safe normalized file extension ("webp", "jpg", or "png").
     */
    fun validateImagePayload(bytes: ByteArray, contentType: String): Result<String> {
        if (bytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Imagem vazia"))
        }
        if (bytes.size > MAX_IMAGE_BYTES) {
            return Result.failure(
                IllegalArgumentException("Imagem excede o limite de 512 KB (${bytes.size / 1024} KB)")
            )
        }

        val mime = contentType.trim().lowercase().substringBefore(";").trim()
        val isWebp = bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()

        val isJpeg = bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()

        val isPng = bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() &&
            bytes[4] == 0x0D.toByte() && bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() && bytes[7] == 0x0A.toByte()

        return when (mime) {
            "image/webp" -> if (isWebp) Result.success("webp")
            else Result.failure(IllegalArgumentException("Arquivo WebP inválido"))

            "image/jpeg", "image/jpg" -> if (isJpeg) Result.success("jpg")
            else Result.failure(IllegalArgumentException("Arquivo JPEG inválido"))

            "image/png" -> if (isPng) Result.success("png")
            else Result.failure(IllegalArgumentException("Arquivo PNG inválido"))

            else -> Result.failure(
                IllegalArgumentException("Formato não suportado ($mime). Use WebP, JPEG ou PNG.")
            )
        }
    }

    /**
     * Extracts the relative object path ONLY if the URL belongs to this store's
     * Supabase Storage namespace, preventing cross-tenant or external URL deletion.
     */
    fun extractManagedObjectPath(
        lojaId: String,
        imageUrl: String?,
        supabaseUrl: String,
        bucket: String
    ): String? {
        val raw = imageUrl?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val safeLoja = lojaId.trim()
        if (safeLoja.isBlank()) return null

        val prefix = "${supabaseUrl.trimEnd('/')}/storage/v1/object/public/$bucket/$safeLoja/"
        if (!raw.startsWith(prefix)) return null

        val withoutQuery = raw.substringBefore("?").substringBefore("#")
        val relativeFile = withoutQuery.removePrefix(prefix)
        if (relativeFile.isBlank() || relativeFile.contains("..") || relativeFile.contains("/")) {
            return null
        }
        return "$safeLoja/$relativeFile"
    }

    private fun ensurePublicBucket(supabaseUrl: String, secretKey: String, bucket: String): Result<Unit> {
        if (bucketReady) return Result.success(Unit)
        synchronized(this) {
            if (bucketReady) return Result.success(Unit)
            val body = """{"id":"$bucket","name":"$bucket","public":true,"file_size_limit":$MAX_IMAGE_BYTES,"allowed_mime_types":["image/webp","image/jpeg","image/png"]}"""
            val request = HttpRequest.newBuilder()
                .uri(URI.create("$supabaseUrl/storage/v1/bucket"))
                .timeout(Duration.ofSeconds(15))
                .header("apikey", secretKey)
                .header("Authorization", "Bearer $secretKey")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build()

            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
            val status = response.statusCode()
            val respBody = response.body().orEmpty()
            val exists = status == 409 ||
                respBody.contains("already exists", ignoreCase = true) ||
                respBody.contains("Duplicate", ignoreCase = true)

            return if (status in 200..299 || exists) {
                bucketReady = true
                Result.success(Unit)
            } else {
                Result.failure(
                    IllegalStateException("Falha ao criar bucket '$bucket' no Supabase Storage (HTTP $status): $respBody")
                )
            }
        }
    }

    suspend fun uploadProductImage(
        lojaId: String,
        bytes: ByteArray,
        contentType: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val ext = validateImagePayload(bytes, contentType).getOrElse { return@withContext Result.failure(it) }
        val normalizedMime = when (ext) {
            "webp" -> "image/webp"
            "jpg" -> "image/jpeg"
            else -> "image/png"
        }

        val (supabaseUrl, secretKey, bucket) = config()
            ?: return@withContext Result.failure(
                IllegalStateException("Supabase Storage não configurado (verifique SUPABASE_URL e SUPABASE_SECRET_KEY).")
            )

        ensurePublicBucket(supabaseUrl, secretKey, bucket).getOrElse {
            return@withContext Result.failure(it)
        }

        val objectPath = "$lojaId/${UUID.randomUUID()}.$ext"
        val uploadUri = URI.create("$supabaseUrl/storage/v1/object/$bucket/$objectPath")
        val request = HttpRequest.newBuilder()
            .uri(uploadUri)
            .timeout(Duration.ofSeconds(20))
            .header("apikey", secretKey)
            .header("Authorization", "Bearer $secretKey")
            .header("Content-Type", normalizedMime)
            .header("x-upsert", "true")
            .header("cache-control", "max-age=31536000")
            .POST(HttpRequest.BodyPublishers.ofByteArray(bytes))
            .build()

        val response = runCatching { httpClient.send(request, HttpResponse.BodyHandlers.ofString()) }
            .getOrElse { return@withContext Result.failure(it) }

        if (response.statusCode() in 200..299) {
            val publicUrl = "$supabaseUrl/storage/v1/object/public/$bucket/$objectPath"
            Result.success(publicUrl)
        } else {
            Result.failure(
                IllegalStateException(
                    "Erro ao enviar imagem para Supabase Storage (HTTP ${response.statusCode()}): ${response.body()}"
                )
            )
        }
    }

    suspend fun deleteManagedImage(lojaId: String, imageUrl: String?) = withContext(Dispatchers.IO) {
        val (supabaseUrl, secretKey, bucket) = config() ?: return@withContext
        val objectPath = extractManagedObjectPath(lojaId, imageUrl, supabaseUrl, bucket) ?: return@withContext

        runCatching {
            val deleteUri = URI.create("$supabaseUrl/storage/v1/object/$bucket/$objectPath")
            val request = HttpRequest.newBuilder()
                .uri(deleteUri)
                .timeout(Duration.ofSeconds(10))
                .header("apikey", secretKey)
                .header("Authorization", "Bearer $secretKey")
                .DELETE()
                .build()
            httpClient.send(request, HttpResponse.BodyHandlers.discarding())
        }
    }
}

