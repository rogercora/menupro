package com.menupro.server

import com.menupro.server.plugins.SupabaseStorageService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SupabaseStorageServiceTest {

    private val validWebp = byteArrayOf(
        'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
        0x14, 0x00, 0x00, 0x00,
        'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte(),
        'V'.code.toByte(), 'P'.code.toByte(), '8'.code.toByte(), 'L'.code.toByte()
    )

    private val validJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00)
    private val validPng = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00
    )

    @Test
    fun `validateImagePayload accepts valid magic bytes for webp jpeg and png`() {
        assertEquals("webp", SupabaseStorageService.validateImagePayload(validWebp, "image/webp").getOrNull())
        assertEquals("jpg", SupabaseStorageService.validateImagePayload(validJpeg, "image/jpeg").getOrNull())
        assertEquals("png", SupabaseStorageService.validateImagePayload(validPng, "image/png").getOrNull())
    }

    @Test
    fun `validateImagePayload rejects invalid magic bytes empty oversize and unsupported mime`() {
        assertTrue(SupabaseStorageService.validateImagePayload(byteArrayOf(), "image/webp").isFailure)
        assertTrue(SupabaseStorageService.validateImagePayload("not-an-image".toByteArray(), "image/webp").isFailure)
        assertTrue(SupabaseStorageService.validateImagePayload(validWebp, "image/svg+xml").isFailure)
        assertTrue(SupabaseStorageService.validateImagePayload(validPng, "image/webp").isFailure)

        val oversized = ByteArray(SupabaseStorageService.MAX_IMAGE_BYTES + 1)
        validWebp.copyInto(oversized)
        assertTrue(SupabaseStorageService.validateImagePayload(oversized, "image/webp").isFailure)
    }

    @Test
    fun `extractManagedObjectPath enforces tenant namespace and blocks traversal or external urls`() {
        val base = "https://demo.supabase.co"
        val bucket = "produtos"
        val lojaA = "11111111-1111-1111-1111-111111111111"
        val lojaB = "22222222-2222-2222-2222-222222222222"

        val ownUrl = "$base/storage/v1/object/public/$bucket/$lojaA/coffee.webp"
        val otherTenantUrl = "$base/storage/v1/object/public/$bucket/$lojaB/coffee.webp"
        val externalUrl = "https://cdn.example.com/$lojaA/coffee.webp"
        val traversalUrl = "$base/storage/v1/object/public/$bucket/$lojaA/../$lojaB/coffee.webp"

        assertEquals("$lojaA/coffee.webp", SupabaseStorageService.extractManagedObjectPath(lojaA, ownUrl, base, bucket))
        assertNull(SupabaseStorageService.extractManagedObjectPath(lojaA, otherTenantUrl, base, bucket))
        assertNull(SupabaseStorageService.extractManagedObjectPath(lojaA, externalUrl, base, bucket))
        assertNull(SupabaseStorageService.extractManagedObjectPath(lojaA, traversalUrl, base, bucket))
        assertNotNull(SupabaseStorageService.extractManagedObjectPath(lojaB, otherTenantUrl, base, bucket))
    }
}

