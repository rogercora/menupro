package com.menupro.server

import com.menupro.server.routes.ALLOWED_KIOSK_COLORS
import com.menupro.server.routes.StoreSettingsDTO
import com.menupro.server.routes.UK_14_ALLERGENS
import com.menupro.server.routes.UpdateStoreSettingsRequest
import com.menupro.server.routes.normalizeAllergens
import com.menupro.server.routes.normalizeCalories
import com.menupro.server.routes.normalizeDietaryTags
import com.menupro.server.routes.normalizeKioskAttractImages
import com.menupro.server.routes.normalizeKioskColor
import com.menupro.server.routes.normalizeKioskInactivitySeconds
import com.menupro.server.routes.normalizeKioskOrientation
import com.menupro.server.routes.normalizeKioskUrl
import com.menupro.server.routes.normalizePromoPrice
import com.menupro.server.routes.normalizeRemovableIngredients
import com.menupro.server.routes.validateStoreRegionLock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KioskSettingsTest {

    @Test
    fun `normalizeKioskOrientation accepts vertical or horizontal and defaults to horizontal`() {
        assertEquals("horizontal", normalizeKioskOrientation(null))
        assertEquals("horizontal", normalizeKioskOrientation(""))
        assertEquals("horizontal", normalizeKioskOrientation("  HORIZONTAL  "))
        assertEquals("vertical", normalizeKioskOrientation("Vertical"))
        assertEquals("horizontal", normalizeKioskOrientation("diagonal"))
    }

    @Test
    fun `normalizeKioskColor accepts curated palette and valid custom hex while rejecting malformed values`() {
        assertEquals("#EA580C", normalizeKioskColor(" #ea580c ", "#15803D"))
        assertEquals("#FFC72C", normalizeKioskColor("#ffc72c", "#EA580C"))
        assertEquals("#006241", normalizeKioskColor("006241", "#EA580C"))
        assertEquals("#EA580C", normalizeKioskColor("#FFF", "#EA580C"))
        assertEquals("#15803D", normalizeKioskColor("#GGGGGG", "#15803D"))
        assertEquals("#EA580C", normalizeKioskColor("not-a-color", "#EA580C"))

        val forbiddenPurples = setOf("#9C27B0", "#7C3AED", "#673AB7", "#8E24AA", "#BA68C8")
        assertEquals(16, ALLOWED_KIOSK_COLORS.size)
        assertTrue(ALLOWED_KIOSK_COLORS.none { it.uppercase() in forbiddenPurples })
    }

    @Test
    fun `normalizeKioskInactivitySeconds clamps between 30 and 180`() {
        assertEquals(60, normalizeKioskInactivitySeconds(null))
        assertEquals(30, normalizeKioskInactivitySeconds(5))
        assertEquals(45, normalizeKioskInactivitySeconds(45))
        assertEquals(180, normalizeKioskInactivitySeconds(999))
    }

    @Test
    fun `normalizeKioskAttractImages keeps only unique http(s) urls capped at 5`() {
        val raw = listOf(
            "https://example.com/1.webp",
            "https://example.com/1.webp",
            "javascript:alert(1)",
            "file:///etc/passwd",
            "",
            "http://example.com/2.webp",
            "https://example.com/3.webp",
            "https://example.com/4.webp",
            "https://example.com/5.webp",
            "https://example.com/6.webp"
        )
        val result = normalizeKioskAttractImages(raw)
        assertEquals(5, result.size)
        assertEquals(
            listOf(
                "https://example.com/1.webp",
                "http://example.com/2.webp",
                "https://example.com/3.webp",
                "https://example.com/4.webp",
                "https://example.com/5.webp"
            ),
            result
        )
        assertEquals("", normalizeKioskUrl("data:image/png;base64,AAAA"))
        assertFalse(result.any { it.startsWith("javascript:") })
    }

    @Test
    fun `validateStoreRegionLock allows updating kiosk visual fields only`() {
        val current = StoreSettingsDTO(
            pais = "UK",
            idioma = "en-GB",
            moeda = "GBP",
            simboloMoeda = "£",
            fusoHorario = "Europe/London"
        )
        val req = UpdateStoreSettingsRequest(
            totemOrientacao = "vertical",
            totemCorDestaque = "#DC2626",
            totemCorBotaoPrincipal = "#15803D",
            totemTituloEspera = "ORDER HERE",
            totemMostrarTelaTipoPedido = true,
            totemTempoInatividadeSegundos = 60
        )
        assertNull(validateStoreRegionLock(current, req))
    }

    @Test
    fun `allergen dietary removable ingredients promo and calories normalizers enforce UK standards`() {
        assertEquals(14, UK_14_ALLERGENS.size)
        assertEquals(
            listOf("gluten", "milk", "sesame"),
            normalizeAllergens(listOf(" GLUTEN ", "milk", "milk", "unknown", "sesame"))
        )
        assertEquals(
            listOf("vegetarian", "halal"),
            normalizeDietaryTags(listOf("Vegetarian", "HALAL", "keto"))
        )
        assertEquals(
            listOf("Onion", "Pickles"),
            normalizeRemovableIngredients(listOf(" Onion ", "onion", "", "Pickles"))
        )
        assertEquals(8.90, normalizePromoPrice(10.50, 8.90))
        assertNull(normalizePromoPrice(10.50, 10.50))
        assertNull(normalizePromoPrice(10.50, 12.00))
        assertNull(normalizePromoPrice(10.50, 0.0))
        assertEquals(650, normalizeCalories(650))
        assertNull(normalizeCalories(0))
        assertEquals(9999, normalizeCalories(25000))
    }
}

