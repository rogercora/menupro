package com.menupro.server

import com.menupro.server.routes.ALLOWED_TILL_TILE_COLORS
import com.menupro.server.routes.normalizeBarcode
import com.menupro.server.routes.normalizeQuickTillPaymentMethod
import com.menupro.server.routes.normalizeTillColor
import com.menupro.server.routes.resolveOrderItemKitchenRouting
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuickTillFoundationTest {

    @Test
    fun `normalizeBarcode trims valid values and returns null for blank`() {
        assertNull(normalizeBarcode(null))
        assertNull(normalizeBarcode(""))
        assertNull(normalizeBarcode("   "))
        assertEquals("5449000000996", normalizeBarcode("  5449000000996  "))
    }

    @Test
    fun `normalizeBarcode rejects control chars and values longer than 64 chars`() {
        assertFailsWith<IllegalArgumentException> {
            normalizeBarcode("12345\n67890")
        }
        assertFailsWith<IllegalArgumentException> {
            normalizeBarcode("123\t456")
        }
        assertFailsWith<IllegalArgumentException> {
            normalizeBarcode("9".repeat(65))
        }
    }

    @Test
    fun `normalizeTillColor accepts allowed palette case-insensitively and rejects purple or invalid`() {
        assertNull(normalizeTillColor(null))
        assertNull(normalizeTillColor("  "))
        for (color in ALLOWED_TILL_TILE_COLORS) {
            assertEquals(color, normalizeTillColor(color.lowercase()))
        }
        assertFailsWith<IllegalArgumentException> {
            normalizeTillColor("#9C27B0")
        }
        assertFailsWith<IllegalArgumentException> {
            normalizeTillColor("invalid")
        }
    }

    @Test
    fun `resolveOrderItemKitchenRouting respects open item default and catalog flag`() {
        assertFalse(resolveOrderItemKitchenRouting(isOpenItem = true, catalogSendToKitchen = true, requestedSendToKitchen = null))
        assertTrue(resolveOrderItemKitchenRouting(isOpenItem = true, catalogSendToKitchen = false, requestedSendToKitchen = true))
        assertTrue(resolveOrderItemKitchenRouting(isOpenItem = false, catalogSendToKitchen = true, requestedSendToKitchen = false))
        assertFalse(resolveOrderItemKitchenRouting(isOpenItem = false, catalogSendToKitchen = false, requestedSendToKitchen = true))
    }

    @Test
    fun `normalizeQuickTillPaymentMethod enforces UK and BR payment methods`() {
        assertEquals("cartao_debito", normalizeQuickTillPaymentMethod("card", "UK"))
        assertEquals("cartao_debito", normalizeQuickTillPaymentMethod("chip_pin", "UK"))
        assertEquals("dinheiro", normalizeQuickTillPaymentMethod("cash", "UK"))
        assertEquals("voucher", normalizeQuickTillPaymentMethod("voucher", "UK"))
        assertFailsWith<IllegalArgumentException> {
            normalizeQuickTillPaymentMethod("pix", "UK")
        }

        assertEquals("pix", normalizeQuickTillPaymentMethod("pix", "BR"))
        assertEquals("cartao_credito", normalizeQuickTillPaymentMethod("credito", "BR"))
        assertEquals("cartao_debito", normalizeQuickTillPaymentMethod("debito", "BR"))
        assertEquals("dinheiro", normalizeQuickTillPaymentMethod("dinheiro", "BR"))
        assertEquals("voucher", normalizeQuickTillPaymentMethod("voucher", "BR"))
        assertFailsWith<IllegalArgumentException> {
            normalizeQuickTillPaymentMethod("crypto", "BR")
        }
    }
}

